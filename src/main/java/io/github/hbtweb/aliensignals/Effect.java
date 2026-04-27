package io.github.hbtweb.aliensignals;

/** Handle to an effect or effect scope; {@link #stop()} disposes it. */
public final class Effect {
    final ReactiveNode node;

    Effect(ReactiveNode node) { this.node = node; }

    public void stop() { Signals.effectOper(node); }
}
