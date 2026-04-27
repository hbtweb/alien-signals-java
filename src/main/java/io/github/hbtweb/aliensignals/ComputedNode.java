package io.github.hbtweb.aliensignals;

import java.util.function.BiPredicate;
import java.util.function.UnaryOperator;

/** Internal node for a computed. */
public class ComputedNode<T> extends ReactiveNode {
    public T value;
    public UnaryOperator<T> getter;

    public BiPredicate<? super T, ? super T> equality;
}
