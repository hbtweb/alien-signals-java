package io.github.hbtweb.aliensignals;

/** A signal. Read with {@link #get()}, write with {@link #set(Object)}. */
public final class Signal<T> {
    final SignalNode<T> node;

    Signal(SignalNode<T> node) { this.node = node; }

    public T get()           { return Signals.signalGet(this); }
    public void set(T value) { Signals.signalSet(this, value); }
}
