package io.github.hbtweb.aliensignals;

import java.util.Objects;
import java.util.function.BiPredicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * Public API: signals, computeds, effects, effect scopes, batching.
 *
 * <p>Port of index.ts from stackblitz/alien-signals 3.2.1. Single-threaded, as
 * upstream is: one shared graph, one active sub, one flush queue.
 */
public final class Signals {
    private Signals() {}

    private static final int HAS_CHILD_EFFECT = 1 << 6;

    private static int cycle       = 0;
    private static int runDepth    = 0;
    private static int batchDepth  = 0;
    private static int notifyIndex = 0;
    private static int queuedLength = 0;
    private static ReactiveNode activeSub;

    private static ReactiveNode[] queued = new ReactiveNode[16];

    private static final ReactiveSystem RS =
        new ReactiveSystem(Signals::updateOper, Signals::notifyOper, Signals::unwatchedOper);

    private static boolean updateOper(ReactiveNode node) {
        if (node instanceof ComputedNode) {
            @SuppressWarnings("unchecked")
            ComputedNode<Object> c = (ComputedNode<Object>) node;
            return updateComputed(c);
        }
        if (node instanceof SignalNode) {
            @SuppressWarnings("unchecked")
            SignalNode<Object> s = (SignalNode<Object>) node;
            return updateSignal(s);
        }

        node.flags = ReactiveFlags.MUTABLE;
        return true;
    }

    private static void notifyOper(ReactiveNode e) {
        int insertIndex = queuedLength;
        int firstInsertedIndex = insertIndex;
        while (true) {
            if (insertIndex == queued.length) {
                queued = java.util.Arrays.copyOf(queued, insertIndex << 1);
            }
            queued[insertIndex++] = e;
            e.flags &= ~ReactiveFlags.WATCHING;
            Link subs = e.subs;
            e = subs != null ? subs.sub : null;
            if (e == null || (e.flags & ReactiveFlags.WATCHING) == 0) {
                break;
            }
        }
        queuedLength = insertIndex;
        while (firstInsertedIndex < --insertIndex) {
            ReactiveNode left = queued[firstInsertedIndex];
            queued[firstInsertedIndex++] = queued[insertIndex];
            queued[insertIndex] = left;
        }
    }

    private static void unwatchedOper(ReactiveNode node) {
        if (node instanceof ComputedNode) {
            if (node.depsTail != null) {
                node.flags = ReactiveFlags.MUTABLE | ReactiveFlags.DIRTY;
                disposeAllDepsInReverse(node);
            }
        } else if (node instanceof SignalNode) {
        } else if (node instanceof EffectNode) {
            effectOper(node);
        } else {
            effectScopeOper(node);
        }
    }

    /** Default change detection: {@link Objects#equals}. */
    public static final BiPredicate<Object, Object> VALUE = Objects::equals;

    /**
     * Change detection matching upstream exactly: value comparison for the Java
     * types JS treats as primitives, identity for everything else. Differs from
     * {@link #VALUE} on aggregates, where upstream re-runs on a fresh-but-equal
     * value and {@link #VALUE} prunes it.
     */
    public static final BiPredicate<Object, Object> UPSTREAM = (a, b) ->
        a == b || (jsPrimitive(a) && a.equals(b));

    private static boolean jsPrimitive(Object o) {
        return o instanceof Number || o instanceof Boolean
            || o instanceof String || o instanceof Character;
    }

    private static <T> boolean changed(BiPredicate<? super T, ? super T> eq, T a, T b) {
        return eq == null ? !Objects.equals(a, b) : !eq.test(a, b);
    }

    public static <T> Signal<T> signal() { return signal(null); }

    public static <T> Signal<T> signal(T initialValue) {
        return signal(initialValue, null);
    }

    /**
     * A signal with its own change detection. {@code equality} returning true
     * means unchanged; {@code null} selects {@link #VALUE}.
     */
    public static <T> Signal<T> signal(T initialValue, BiPredicate<? super T, ? super T> equality) {
        SignalNode<T> n = new SignalNode<>();
        n.currentValue = initialValue;
        n.pendingValue = initialValue;
        n.flags        = ReactiveFlags.MUTABLE;
        n.equality     = equality;
        return new Signal<>(n);
    }

    public static <T> Computed<T> computed(UnaryOperator<T> getter) {
        return computed(getter, null);
    }

    /** A computed with its own change detection; {@code null} selects {@link #VALUE}. */
    public static <T> Computed<T> computed(UnaryOperator<T> getter,
                                           BiPredicate<? super T, ? super T> equality) {
        ComputedNode<T> n = new ComputedNode<>();
        n.value    = null;
        n.getter   = getter;
        n.flags    = ReactiveFlags.NONE;
        n.equality = equality;
        return new Computed<>(n);
    }

    public static Effect effect(Runnable fn) {
        return effectWithCleanup(() -> { fn.run(); return null; });
    }

    /** An effect whose body returns a cleanup, run before each re-run and on disposal. */
    public static Effect effectWithCleanup(Supplier<Runnable> fn) {
        EffectNode e = new EffectNode();
        e.fn    = fn;
        e.flags = ReactiveFlags.WATCHING | ReactiveFlags.RECURSED_CHECK;
        ReactiveNode prevSub = setActiveSub(e);
        if (prevSub != null) {
            RS.link(e, prevSub, 0);
            prevSub.flags |= HAS_CHILD_EFFECT;
        }
        try {
            ++runDepth;
            e.cleanup = e.fn.get();
        } finally {
            --runDepth;
            activeSub = prevSub;
            e.flags &= ~ReactiveFlags.RECURSED_CHECK;
        }
        return new Effect(e);
    }

    public static Effect effectScope(Runnable fn) {
        ScopeNode e = new ScopeNode();
        e.flags = ReactiveFlags.MUTABLE;
        ReactiveNode prevSub = setActiveSub(e);
        if (prevSub != null) {
            RS.link(e, prevSub, 0);
            prevSub.flags |= HAS_CHILD_EFFECT;
        }
        try {
            fn.run();
        } finally {
            activeSub = prevSub;
        }
        return new Effect(e);
    }

    public static boolean isSignal(Object o) { return o instanceof Signal; }

    public static boolean isComputed(Object o) { return o instanceof Computed; }

    public static boolean isEffect(Object o) {
        return o instanceof Effect e && e.node instanceof EffectNode;
    }

    public static boolean isEffectScope(Object o) {
        return o instanceof Effect e && e.node instanceof ScopeNode;
    }

    public static void startBatch() {
        ++batchDepth;
    }

    public static void endBatch() {
        if (--batchDepth == 0) {
            flush();
        }
    }

    public static void batch(Runnable fn) {
        startBatch();
        try {
            fn.run();
        } finally {
            endBatch();
        }
    }

    public static <T> T batch(Supplier<T> fn) {
        startBatch();
        try {
            return fn.get();
        } finally {
            endBatch();
        }
    }

    public static int getBatchDepth() { return batchDepth; }

    /** Run {@code fn} without subscribing its reads to the active sub. */
    public static <T> T untrack(Supplier<T> fn) {
        ReactiveNode prev = setActiveSub(null);
        try { return fn.get(); }
        finally { activeSub = prev; }
    }

    public static void untrack(Runnable fn) {
        ReactiveNode prev = setActiveSub(null);
        try { fn.run(); }
        finally { activeSub = prev; }
    }

    public static ReactiveNode getActiveSub() { return activeSub; }

    public static ReactiveNode setActiveSub(ReactiveNode sub) {
        ReactiveNode prev = activeSub;
        activeSub = sub;
        return prev;
    }

    /** Propagate from everything read inside {@code fn}, then discard the tracking. */
    public static void trigger(Runnable fn) {
        ScopeNode sub = new ScopeNode();
        sub.flags = ReactiveFlags.WATCHING;
        ReactiveNode prevSub = setActiveSub(sub);
        try {
            fn.run();
        } finally {
            activeSub = prevSub;
            sub.flags = ReactiveFlags.NONE;
            Link link = sub.deps;
            while (link != null) {
                ReactiveNode dep = link.dep;
                link = RS.unlink(link, sub);
                Link subs = dep.subs;
                if (subs != null) {
                    RS.propagate(subs, runDepth != 0);
                    RS.shallowPropagate(subs);
                }
            }
            if (batchDepth == 0) {
                flush();
            }
        }
    }

    static <T> T signalGet(Signal<T> s) {
        SignalNode<T> self = s.node;
        if ((self.flags & ReactiveFlags.DIRTY) != 0) {
            if (updateSignal(self)) {
                Link subs = self.subs;
                if (subs != null) {
                    RS.shallowPropagate(subs);
                }
            }
        }
        ReactiveNode sub = activeSub;
        if (sub != null) {
            RS.link(self, sub, cycle);
        }
        return self.currentValue;
    }

    static <T> void signalSet(Signal<T> s, T value) {
        SignalNode<T> self = s.node;
        T prev = self.pendingValue;
        self.pendingValue = value;
        if (changed(self.equality, prev, value)) {
            self.flags = ReactiveFlags.MUTABLE | ReactiveFlags.DIRTY;
            Link subs = self.subs;
            if (subs != null) {
                RS.propagate(subs, runDepth != 0);
                if (batchDepth == 0) {
                    flush();
                }
            }
        }
    }

    static <T> T computedGet(Computed<T> c) {
        ComputedNode<T> self = c.node;
        int flags = self.flags;

        boolean recompute;
        if ((flags & ReactiveFlags.DIRTY) != 0) {
            recompute = true;
        } else if ((flags & ReactiveFlags.PENDING) != 0) {
            if (RS.checkDirty(self.deps, self)) {
                recompute = true;
            } else {
                self.flags = flags & ~ReactiveFlags.PENDING;
                recompute = false;
            }
        } else {
            recompute = false;
        }

        if (recompute) {
            if (updateComputed(self)) {
                Link subs = self.subs;
                if (subs != null) {
                    RS.shallowPropagate(subs);
                }
            }
        } else if (flags == ReactiveFlags.NONE) {
            self.flags = ReactiveFlags.MUTABLE | ReactiveFlags.RECURSED_CHECK;
            ReactiveNode prevSub = setActiveSub(self);
            try {
                self.value = self.getter.apply(null);
            } finally {
                activeSub = prevSub;
                self.flags &= ~ReactiveFlags.RECURSED_CHECK;
            }
        }

        ReactiveNode sub = activeSub;
        if (sub != null) {
            RS.link(self, sub, cycle);
        }
        return self.value;
    }

    private static <T> boolean updateComputed(ComputedNode<T> c) {
        dropChildEffects(c);
        c.depsTail = null;
        c.flags = ReactiveFlags.MUTABLE | ReactiveFlags.RECURSED_CHECK;
        ReactiveNode prevSub = setActiveSub(c);
        try {
            ++cycle;
            T oldValue = c.value;
            T newValue = c.getter.apply(oldValue);
            c.value = newValue;
            return changed(c.equality, oldValue, newValue);
        } finally {
            activeSub = prevSub;
            c.flags &= ~ReactiveFlags.RECURSED_CHECK;
            purgeDeps(c);
        }
    }

    private static <T> boolean updateSignal(SignalNode<T> s) {
        s.flags = ReactiveFlags.MUTABLE;
        T prev = s.currentValue;
        s.currentValue = s.pendingValue;
        return changed(s.equality, prev, s.currentValue);
    }

    private static void dropChildEffects(ReactiveNode owner) {
        if ((owner.flags & HAS_CHILD_EFFECT) == 0) {
            return;
        }
        Link link = owner.depsTail;
        while (link != null) {
            Link prev = link.prevDep;
            ReactiveNode dep = link.dep;
            if (!(dep instanceof ComputedNode) && !(dep instanceof SignalNode)) {
                RS.unlink(link, owner);
            }
            link = prev;
        }
    }

    private static void run(ReactiveNode e) {
        int flags = e.flags;
        if ((flags & ReactiveFlags.DIRTY) != 0
            || ((flags & ReactiveFlags.PENDING) != 0 && RS.checkDirty(e.deps, e))) {
            dropChildEffects(e);

            if (e instanceof EffectNode en && en.cleanup != null) {
                runCleanup(en);

                if (e.flags == ReactiveFlags.NONE) {
                    return;
                }
            }

            EffectNode en = (EffectNode) e;
            e.depsTail = null;
            e.flags = ReactiveFlags.WATCHING | ReactiveFlags.RECURSED_CHECK;
            ReactiveNode prevSub = setActiveSub(e);
            try {
                ++cycle;
                ++runDepth;
                en.cleanup = en.fn.get();
            } finally {
                --runDepth;
                activeSub = prevSub;
                e.flags &= ~ReactiveFlags.RECURSED_CHECK;
                purgeDeps(e);
            }
        } else if (e.deps != null) {
            e.flags = ReactiveFlags.WATCHING | (flags & HAS_CHILD_EFFECT);
        }
    }

    private static void flush() {
        try {
            while (notifyIndex < queuedLength) {
                ReactiveNode e = queued[notifyIndex];
                queued[notifyIndex++] = null;
                run(e);
            }
        } finally {
            while (notifyIndex < queuedLength) {
                ReactiveNode e = queued[notifyIndex];
                queued[notifyIndex++] = null;
                e.flags |= ReactiveFlags.WATCHING | ReactiveFlags.RECURSED;
            }
            notifyIndex = 0;
            queuedLength = 0;
        }
    }

    private static void runCleanup(EffectNode e) {
        Runnable cleanup = e.cleanup;
        e.cleanup = null;
        ReactiveNode prevSub = activeSub;
        activeSub = null;
        try {
            cleanup.run();
        } finally {
            activeSub = prevSub;
        }
    }

    static void effectOper(ReactiveNode self) {
        effectScopeOper(self);
        if (self instanceof EffectNode en && en.cleanup != null) {
            runCleanup(en);
        }
    }

    static void effectScopeOper(ReactiveNode self) {
        self.flags = ReactiveFlags.NONE;
        disposeAllDepsInReverse(self);
        Link sub = self.subs;
        if (sub != null) {
            RS.unlink(sub);
        }
    }

    private static void disposeAllDepsInReverse(ReactiveNode sub) {
        Link link = sub.depsTail;
        while (link != null) {
            Link prev = link.prevDep;
            RS.unlink(link, sub);
            link = prev;
        }
    }

    private static void purgeDeps(ReactiveNode sub) {
        Link depsTail = sub.depsTail;
        Link dep = depsTail != null ? depsTail.nextDep : sub.deps;
        while (dep != null) {
            dep = RS.unlink(dep, sub);
        }
    }
}
