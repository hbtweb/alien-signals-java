package io.github.hbtweb.aliensignals;

/** Base node in the dependency graph. Fields are public: the algorithm reads and writes them directly. */
public class ReactiveNode {
    public Link deps;
    public Link depsTail;
    public Link subs;
    public Link subsTail;
    public int  flags;
}
