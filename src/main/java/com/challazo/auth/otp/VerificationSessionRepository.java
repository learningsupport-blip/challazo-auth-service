package com.challazo.auth.otp;

import java.time.Instant;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface VerificationSessionRepository extends JpaRepository<VerificationSession, UUID> {

    @Modifying
    @Query("DELETE FROM VerificationSession s WHERE s.expiresAt < :now")
    int deleteExpired(@Param("now") Instant now);

    /** The user's profile sessions, and sign-up sessions for their email (those have no user_id yet). */
    @Modifying(flushAutomatically = true)
    @Query("DELETE FROM VerificationSession s WHERE s.userId = :userId"
            + " OR (s.purpose = 'register' AND LOWER(s.email) = LOWER(:email))")
    int deleteForUser(@Param("userId") UUID userId, @Param("email") String email);

    @Modifying(flushAutomatically = true)
    @Query("DELETE FROM VerificationSession s WHERE s.userId = :userId AND s.purpose = :purpose")
    int deleteForUserAndPurpose(@Param("userId") UUID userId, @Param("purpose") String purpose);
}
