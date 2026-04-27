package io.github.hbtweb.aliensignals;

/** An edge, member of both the subscriber's deps list and the dependency's subs list. */
public final class Link {
    public int           version;
    public ReactiveNode  dep;
    public ReactiveNode  sub;
    public Link          prevSub;
    public Link          nextSub;
    public Link          prevDep;
    public Link          nextDep;
}
