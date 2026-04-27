package io.github.hbtweb.aliensignals;

/** A computed. Read with {@link #get()}. */
public final class Computed<T> {
    final ComputedNode<T> node;

    Computed(ComputedNode<T> node) { this.node = node; }

    public T get() { return Signals.computedGet(this); }
}
