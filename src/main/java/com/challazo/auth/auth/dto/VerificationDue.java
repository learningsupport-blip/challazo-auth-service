package com.challazo.auth.auth.dto;

/**
 * Channels a signed-in user must still verify. Always false here: challazo-backend's
 * "release verification to a batch" flow is not part of this service.
 */
public record VerificationDue(boolean email, boolean mobile) {

    public static final VerificationDue NONE = new VerificationDue(false, false);
}
