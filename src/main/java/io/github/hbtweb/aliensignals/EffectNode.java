package io.github.hbtweb.aliensignals;

import java.util.function.Supplier;

/** Internal node for an effect. */
public class EffectNode extends ReactiveNode {
    public Supplier<Runnable> fn;
    public Runnable cleanup;
}
