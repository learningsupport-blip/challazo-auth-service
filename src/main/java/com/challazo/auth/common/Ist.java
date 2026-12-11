package com.challazo.auth.common;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;

/** Timestamps go out in India Standard Time (+05:30), the same as challazo-backend. */
public final class Ist {

    public static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");

    private Ist() {
    }

    public static OffsetDateTime of(Instant instant) {
        return instant == null ? null : instant.atZone(ZONE).toOffsetDateTime();
    }
}
