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
}
