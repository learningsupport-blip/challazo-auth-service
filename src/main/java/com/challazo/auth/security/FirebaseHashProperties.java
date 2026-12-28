package com.challazo.auth.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * app.firebase-hash.*: the project's password hash parameters from the Firebase console
 * (Authentication, Users, "Password hash parameters"). All four, or none.
 */
@ConfigurationProperties("app.firebase-hash")
public record FirebaseHashProperties(String signerKey, String saltSeparator, Integer rounds, Integer memCost) {

    /** Never print the key or the separator. */
    @Override
    public String toString() {
        return "FirebaseHashProperties[signerKey=***, saltSeparator=***, rounds=" + rounds + ", memCost=" + memCost + "]";
    }
}
