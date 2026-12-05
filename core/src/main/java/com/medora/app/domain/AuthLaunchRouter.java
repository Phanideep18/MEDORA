package com.medora.app.domain;

/** Deterministic startup routing policy enforcing authentication-first entry. */
public final class AuthLaunchRouter {
    public enum Destination { AUTH, LOADING, DASHBOARD }

    private AuthLaunchRouter() {}

    /** Returns where the entry gate should route on launch. */
    public static Destination routeFromEntry(boolean authenticated) {
        return authenticated ? Destination.LOADING : Destination.AUTH;
    }

    /** Returns where MainActivity must route when opened directly (e.g., notification or resume). */
    public static Destination routeFromDashboardEntry(boolean authenticated, boolean sessionInitializedForUser) {
        if (!authenticated) return Destination.AUTH;
        return sessionInitializedForUser ? Destination.DASHBOARD : Destination.LOADING;
    }
}
