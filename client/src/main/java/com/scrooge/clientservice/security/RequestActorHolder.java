package com.scrooge.clientservice.security;

// Holds the authenticated user (RequestActor) for the current request thread,
// allowing business logic to access caller identity and roles without passing
// them through every method.
public final class RequestActorHolder {
    private static final ThreadLocal<RequestActor> ACTOR_CONTEXT = new ThreadLocal<>();

    private RequestActorHolder() {
    }

    public static void set(RequestActor actor) {
        ACTOR_CONTEXT.set(actor);
    }

    public static RequestActor getRequired() {
        RequestActor actor = ACTOR_CONTEXT.get();
        if (actor == null) {
            throw new IllegalStateException("No request actor present in context");
        }
        return actor;
    }

    public static void clear() {
        ACTOR_CONTEXT.remove();
    }
}
