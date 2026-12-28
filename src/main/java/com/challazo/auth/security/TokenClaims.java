package com.challazo.auth.security;

/** Claim names in our access tokens. */
public final class TokenClaims {

    public static final String ROLE = "role";
    public static final String PERMISSIONS = "permissions";
    public static final String PRODUCT_ID = "product_id";
    public static final String PRODUCT_CATEGORY = "product_category";
    public static final String UNIVERSITY_ID = "university_id";
    public static final String BATCH_ID = "batch_id";
    public static final String PROFILE_COMPLETED = "profile_completed";
    /** The Firebase user ID of a migrated user (challazo-backend's Firestore ID); absent otherwise. */
    public static final String LEGACY_UID = "legacy_uid";

    private TokenClaims() {
    }
}
