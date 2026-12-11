package com.challazo.auth.security;

/**
 * Permission keys and the {@code @PreAuthorize} rules that use them.
 *
 * Same keys as challazo-backend's access_service. Built-in ADMIN and SUPER_ADMIN may
 * call every admin endpoint; a custom staff role needs the endpoint's permission.
 * The JWT filter (login phase) will turn the token's role into ROLE_xxx and its
 * permissions into plain authorities, so these rules start working then.
 */
public final class Permissions {

    public static final String PRODUCT_MANAGEMENT = "product_management";
    public static final String UNIVERSITY_MANAGEMENT = "university_management";
    public static final String BATCH_MANAGEMENT = "batch_management";

    private static final String ADMIN = "hasAnyRole('ADMIN','SUPER_ADMIN')";

    public static final String CAN_MANAGE_PRODUCTS = ADMIN + " or hasAuthority('" + PRODUCT_MANAGEMENT + "')";
    public static final String CAN_MANAGE_UNIVERSITIES = ADMIN + " or hasAuthority('" + UNIVERSITY_MANAGEMENT + "')";
    public static final String CAN_MANAGE_BATCHES = ADMIN + " or hasAuthority('" + BATCH_MANAGEMENT + "')";

    private Permissions() {
    }
}
