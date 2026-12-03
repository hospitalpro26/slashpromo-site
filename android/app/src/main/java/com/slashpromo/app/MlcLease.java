package com.slashpromo.app;

/** Pure lease policy, separately testable without Android or a wall-clock dependency. */
final class MlcLease {
    static final long MAX_LEASE_MS = 7L * 24 * 60 * 60 * 1000;
    static final long CLOCK_TOLERANCE_MS = 120_000;

    private MlcLease() {}

    static boolean valid(long serverTime, long expiresAt, long acceptedElapsed,
                         long lastElapsed, long nowElapsed, long lastWall, long nowWall,
                         String acceptedBoot, String nowBoot) {
        if (serverTime <= 0 || expiresAt <= serverTime
                || expiresAt - serverTime > MAX_LEASE_MS
                || acceptedElapsed < 0 || lastElapsed < acceptedElapsed
                || nowElapsed < lastElapsed || lastWall <= 0 || nowWall <= 0
                || nowWall < lastWall - CLOCK_TOLERANCE_MS
                || acceptedBoot == null || !acceptedBoot.equals(nowBoot)) return false;
        long elapsed = nowElapsed - acceptedElapsed;
        return elapsed < expiresAt - serverTime;
    }
}
