package io.github.hbtweb.aliensignals;

/** Bit flags mirroring {@code ReactiveFlags} from system.ts. */
public final class ReactiveFlags {
    public static final int NONE           = 0;
    public static final int MUTABLE        = 1 << 0;
    public static final int WATCHING       = 1 << 1;
    public static final int RECURSED_CHECK = 1 << 2;
    public static final int RECURSED       = 1 << 3;
    public static final int DIRTY          = 1 << 4;
    public static final int PENDING        = 1 << 5;

    private ReactiveFlags() {}
}
