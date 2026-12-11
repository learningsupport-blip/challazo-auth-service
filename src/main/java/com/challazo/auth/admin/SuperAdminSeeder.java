package com.challazo.auth.admin;

import java.time.Clock;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import com.challazo.auth.auth.dto.Emails;
import com.challazo.auth.common.StrongPassword;
import com.challazo.auth.user.User;
import com.challazo.auth.user.UserRepository;
import com.challazo.auth.user.UserRole;

/**
 * On startup, creates the first Super Admin from SUPER_ADMIN_EMAIL / SUPER_ADMIN_PASSWORD
 * when no Super Admin exists yet. Does nothing when those are unset or one already exists.
 */
@Component
public class SuperAdminSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SuperAdminSeeder.class);

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;
    private final String email;
    private final String password;
    private final String firstName;
    private final String lastName;

    public SuperAdminSeeder(UserRepository users, PasswordEncoder passwordEncoder, Clock clock,
            @Value("${app.super-admin.email:}") String email,
            @Value("${app.super-admin.password:}") String password,
            @Value("${app.super-admin.first-name:Super}") String firstName,
            @Value("${app.super-admin.last-name:Admin}") String lastName) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
        this.email = email;
        this.password = password;
        this.firstName = firstName;
        this.lastName = lastName;
    }

    @Override
    public void run(ApplicationArguments args) {
        seed();
    }

    /** Returns true when a Super Admin was created. */
    public boolean seed() {
        String normalized = Emails.normalize(email);
        if (normalized == null || password == null || password.isBlank()) {
            return false;
        }
        if (users.existsByRole(UserRole.SUPER_ADMIN)) {
            return false;
        }
        if (users.existsByEmail(normalized)) {
            log.warn("Not seeding the Super Admin: {} is already used by another account", normalized);
            return false;
        }
        String weakness = StrongPassword.Validator.problem(password);
        if (weakness != null) {
            throw new IllegalStateException("SUPER_ADMIN_PASSWORD is too weak: " + weakness);
        }
        User admin = new User(normalized, passwordEncoder.encode(password), firstName.strip(), lastName.strip(),
                UserRole.SUPER_ADMIN);
        admin.setEmailVerifiedAt(clock.instant());
        admin.setProfileCompleted(true);
        users.saveAndFlush(admin);
        log.info("Created the Super Admin {}", normalized);
        return true;
    }
}
