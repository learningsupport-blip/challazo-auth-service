package com.challazo.auth.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import com.challazo.auth.security.FirebaseScrypt;
import com.challazo.auth.user.User;

/**
 * Checks a user's password. A user migrated from Firebase who hasn't logged in here yet has
 * Firebase's hash instead of BCrypt: when the password is right, it is saved as BCrypt and the
 * Firebase hash and salt are removed (written when the caller's transaction commits).
 */
@Component
public class PasswordCheck {

    private static final Logger log = LoggerFactory.getLogger(PasswordCheck.class);

    // A real BCrypt hash, so an unknown email or a user without a password takes as long as a wrong password.
    static final String DUMMY_HASH = "$2a$10$7EqJtq98hPqEX7fNZaFWoOhi5BWX4Z6sXa5mJm1F6V8sWz6sCYzQy";

    private final PasswordEncoder passwordEncoder;
    private final FirebaseScrypt firebase;

    public PasswordCheck(PasswordEncoder passwordEncoder, FirebaseScrypt firebase) {
        this.passwordEncoder = passwordEncoder;
        this.firebase = firebase;
    }

    /** False for a null user, a user without a password, or a wrong password. */
    public boolean matches(User user, String password) {
        if (user != null && user.hasFirebasePassword()) {
            if (!firebase.isConfigured()) {
                log.error("User {} has a Firebase password hash, but the FIREBASE_HASH_* settings are not set",
                        user.getId());
                return false;
            }
            if (!firebase.matches(password, user.getFirebasePasswordHash(), user.getFirebaseSalt())) {
                return false;
            }
            user.replacePassword(passwordEncoder.encode(password));
            return true;
        }
        String hash = user == null || user.getPasswordHash() == null ? DUMMY_HASH : user.getPasswordHash();
        boolean ok = password != null && passwordEncoder.matches(password, hash);
        return ok && user != null && user.getPasswordHash() != null;
    }
}
