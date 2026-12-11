package com.challazo.auth.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.challazo.auth.IntegrationTest;
import com.challazo.auth.user.User;
import com.challazo.auth.user.UserRepository;
import com.challazo.auth.user.UserRole;

@IntegrationTest
class SuperAdminSeederTest {

    @Autowired
    UserRepository users;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    Clock clock;

    private SuperAdminSeeder seeder(String email, String password) {
        return new SuperAdminSeeder(users, passwordEncoder, clock, email, password, "Super", "Admin");
    }

    @Test
    void createsOnceFromSettings() {
        assertThat(seeder("", "").seed()).isFalse();
        assertThat(seeder("Root@Example.com", "SuperAdmin123").seed()).isTrue();
        User root = users.findByEmail("root@example.com").orElseThrow();
        assertThat(root.getRole()).isEqualTo(UserRole.SUPER_ADMIN);
        assertThat(root.isProfileCompleted()).isTrue();
        assertThat(root.isEmailVerified()).isTrue();
        assertThat(root.getName()).isEqualTo("Super Admin");
        assertThat(passwordEncoder.matches("SuperAdmin123", root.getPasswordHash())).isTrue();
        // Already have one: nothing happens.
        assertThat(seeder("other@example.com", "SuperAdmin123").seed()).isFalse();
    }

    @Test
    void refusesWeakPassword() {
        assertThatThrownBy(() -> seeder("root@example.com", "password").seed())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("SUPER_ADMIN_PASSWORD is too weak");
    }
}
