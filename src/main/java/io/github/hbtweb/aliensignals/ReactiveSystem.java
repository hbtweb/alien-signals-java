package io.github.hbtweb.aliensignals;

import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Algorithm core: link, unlink, propagate, checkDirty, shallowPropagate.
 *
 * <p>Port of system.ts from stackblitz/alien-signals 3.2.1, parameterised over
 * the {@code update}, {@code notify} and {@code unwatched} callbacks the
 * TypeScript passes to {@code createReactiveSystem}.
 */
public final class ReactiveSystem {
    private final Predicate<ReactiveNode> update;
    private final Consumer<ReactiveNode>  notify;
    private final Consumer<ReactiveNode>  unwatched;

    public ReactiveSystem(Predicate<ReactiveNode> update,
                          Consumer<ReactiveNode>  notify,
                          Consumer<ReactiveNode>  unwatched) {
        this.update    = update;
        this.notify    = notify;
        this.unwatched = unwatched;
    }

    private Link[] stack = new Link[32];
    private int sp = 0;

    private void push(Link link) {
        Link[] s = stack;
        if (sp == s.length) {
            s = stack = java.util.Arrays.copyOf(s, sp << 1);
        }
        s[sp++] = link;
    }

    private void unwind(int base) {
        while (sp > base) {
            stack[--sp] = null;
        }
    }

    public void link(ReactiveNode dep, ReactiveNode sub, int version) {
        Link prevDep = sub.depsTail;
        if (prevDep != null && prevDep.dep == dep) {
            return;
        }
        Link nextDep = prevDep != null ? prevDep.nextDep : sub.deps;
        if (nextDep != null && nextDep.dep == dep) {
            nextDep.version = version;
            sub.depsTail = nextDep;
            return;
        }
        Link prevSub = dep.subsTail;
        if (prevSub != null && prevSub.version == version && prevSub.sub == sub) {
            return;
        }
        Link newLink = new Link();
        newLink.version = version;
        newLink.dep     = dep;
        newLink.sub     = sub;
        newLink.prevDep = prevDep;
        newLink.nextDep = nextDep;
        newLink.prevSub = prevSub;
        newLink.nextSub = null;
        sub.depsTail = newLink;
        dep.subsTail = newLink;
        if (nextDep != null) {
            nextDep.prevDep = newLink;
        }
        if (prevDep != null) {
            prevDep.nextDep = newLink;
        } else {
            sub.deps = newLink;
        }
        if (prevSub != null) {
            prevSub.nextSub = newLink;
        } else {
            dep.subs = newLink;
        }
    }

    public Link unlink(Link link) {
        return unlink(link, link.sub);
    }

    public Link unlink(Link link, ReactiveNode sub) {
        ReactiveNode dep = link.dep;
        Link prevDep = link.prevDep;
        Link nextDep = link.nextDep;
        Link nextSub = link.nextSub;
        Link prevSub = link.prevSub;
        if (nextDep != null) {
            nextDep.prevDep = prevDep;
        } else {
            sub.depsTail = prevDep;
        }
        if (prevDep != null) {
            prevDep.nextDep = nextDep;
        } else {
            sub.deps = nextDep;
        }
        if (nextSub != null) {
            nextSub.prevSub = prevSub;
        } else {
            dep.subsTail = prevSub;
        }
        if (prevSub != null) {
            prevSub.nextSub = nextSub;
        } else {
            dep.subs = nextSub;
            if (nextSub == null) {
                unwatched.accept(dep);
            }
        }
        return nextDep;
    }

    /**
     * @param innerWrite whether the write originated inside a running effect,
     *                   which additionally marks freshly-Pending subs Recursed
     */
    public void propagate(Link link, boolean innerWrite) {
        Link next = link.nextSub;
        final int base = sp;

        try {
            outer:
            while (true) {
                ReactiveNode sub = link.sub;
                int flags = sub.flags;

                if ((flags & (ReactiveFlags.RECURSED_CHECK | ReactiveFlags.RECURSED
                              | ReactiveFlags.DIRTY | ReactiveFlags.PENDING)) == 0) {
                    sub.flags = flags | ReactiveFlags.PENDING;
                    if (innerWrite) {
                        sub.flags |= ReactiveFlags.RECURSED;
                    }
                } else if ((flags & (ReactiveFlags.RECURSED_CHECK | ReactiveFlags.RECURSED)) == 0) {
                    flags = ReactiveFlags.NONE;
                } else if ((flags & ReactiveFlags.RECURSED_CHECK) == 0) {
                    sub.flags = (flags & ~ReactiveFlags.RECURSED) | ReactiveFlags.PENDING;
                } else if ((flags & (ReactiveFlags.DIRTY | ReactiveFlags.PENDING)) == 0
                           && isValidLink(link, sub)) {
                    sub.flags = flags | (ReactiveFlags.RECURSED | ReactiveFlags.PENDING);
                    flags &= ReactiveFlags.MUTABLE;
                } else {
                    flags = ReactiveFlags.NONE;
                }

                if ((flags & ReactiveFlags.WATCHING) != 0) {
                    notify.accept(sub);
                }

                if ((flags & ReactiveFlags.MUTABLE) != 0) {
                    Link subSubs = sub.subs;
                    if (subSubs != null) {
                        link = subSubs;
                        Link nextSub = link.nextSub;
                        if (nextSub != null) {
                            push(next);
                            next = nextSub;
                        }
                        continue;
                    }
                }

                if ((link = next) != null) {
                    next = link.nextSub;
                    continue;
                }

                while (sp > base) {
                    link = stack[--sp];
                    stack[sp] = null;
                    if (link != null) {
                        next = link.nextSub;
                        continue outer;
                    }
                }

                break;
            }
        } finally {
            unwind(base);
        }
    }

    public boolean checkDirty(Link link, ReactiveNode sub) {
        final int base = sp;
        int checkDepth = 0;
        boolean dirty = false;

        try {
            outer:
            while (true) {
                ReactiveNode dep = link.dep;
                int flags = dep.flags;

                if ((sub.flags & ReactiveFlags.DIRTY) != 0) {
                    dirty = true;
                } else if ((flags & (ReactiveFlags.MUTABLE | ReactiveFlags.DIRTY))
                           == (ReactiveFlags.MUTABLE | ReactiveFlags.DIRTY)) {
                    Link subs = dep.subs;
                    if (update.test(dep)) {
                        if (subs.nextSub != null) {
                            shallowPropagate(subs);
                        }
                        dirty = true;
                    }
                } else if ((flags & (ReactiveFlags.MUTABLE | ReactiveFlags.PENDING))
                           == (ReactiveFlags.MUTABLE | ReactiveFlags.PENDING)) {
                    push(link);
                    link = dep.deps;
                    sub  = dep;
                    ++checkDepth;
                    continue;
                }

                if (!dirty) {
                    Link nextDep = link.nextDep;
                    if (nextDep != null) {
                        link = nextDep;
                        continue;
                    }
                }

                while (checkDepth-- > 0) {
                    link = stack[--sp];
                    stack[sp] = null;
                    if (dirty) {
                        Link subs = sub.subs;
                        if (update.test(sub)) {
                            if (subs.nextSub != null) {
                                shallowPropagate(subs);
                            }
                            sub = link.sub;
                            continue;
                        }
                        dirty = false;
                    } else {
                        sub.flags &= ~ReactiveFlags.PENDING;
                    }
                    sub = link.sub;
                    Link nextDep = link.nextDep;
                    if (nextDep != null) {
                        link = nextDep;
                        continue outer;
                    }
                }

                return dirty && sub.flags != 0;
            }
        } finally {
            unwind(base);
        }
    }

    public void shallowPropagate(Link link) {
        do {
            ReactiveNode sub = link.sub;
            int flags = sub.flags;
            if ((flags & (ReactiveFlags.PENDING | ReactiveFlags.DIRTY)) == ReactiveFlags.PENDING) {
                sub.flags = flags | ReactiveFlags.DIRTY;

                if ((flags & (ReactiveFlags.WATCHING | ReactiveFlags.RECURSED_CHECK))
                    == ReactiveFlags.WATCHING) {
                    notify.accept(sub);
                }
            }
            link = link.nextSub;
        } while (link != null);
    }

    private static boolean isValidLink(Link checkLink, ReactiveNode sub) {
        Link link = sub.depsTail;
        while (link != null) {
            if (link == checkLink) {
                return true;
            }
            link = link.prevDep;
        }
        return false;
    }
}
