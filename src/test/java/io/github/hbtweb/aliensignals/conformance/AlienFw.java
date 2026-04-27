package io.github.hbtweb.aliensignals.conformance;

import io.github.hbtweb.aliensignals.Computed;
import io.github.hbtweb.aliensignals.Effect;
import io.github.hbtweb.aliensignals.Signal;
import io.github.hbtweb.aliensignals.Signals;

import java.util.function.Supplier;

/** Binds the conformance surface to this library. */
public final class AlienFw implements Fw {

    @Override
    public <T> Sig<T> signal(T initialValue) {
        Signal<T> s = Signals.signal(initialValue);
        return new Sig<T>() {
            public T read()        { return s.get(); }
            public void write(T v) { s.set(v); }
        };
    }

    @Override
    public <T> Comp<T> computed(Supplier<T> fn) {
        // The library's compute function takes the previous value. The suite's
        // does not.
        Computed<T> c = Signals.computed(prev -> fn.get());
        return c::get;
    }

    @Override
    public Runnable effect(Runnable fn) {
        Effect e = Signals.effect(fn);
        return e::stop;
    }

    @Override
    public Runnable effectWithCleanup(java.util.function.Supplier<Runnable> fn) {
        Effect e = Signals.effectWithCleanup(fn);
        return e::stop;
    }

    @Override
    public void run(Runnable fn) {
        // fw.run is effectScope(fn)() upstream: run the body, then dispose.
        Signals.effectScope(fn).stop();
    }

    @Override
    public void batch(Runnable fn) { Signals.batch(fn); }

    @Override
    public <T> T batchValue(Supplier<T> fn) { return Signals.batch(fn); }

    @Override
    public <T> T untracked(Supplier<T> fn) { return Signals.untrack(fn); }
}
