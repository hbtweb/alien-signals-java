package io.github.hbtweb.aliensignals;

import java.util.function.BiPredicate;

/** Internal node for a signal. Writes land in {@code pendingValue}; reads return {@code currentValue}. */
public class SignalNode<T> extends ReactiveNode {
    public T currentValue;
    public T pendingValue;

    public BiPredicate<? super T, ? super T> equality;
}
