package com.challazo.auth.otp;

import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import com.challazo.auth.common.BaseEntity;

/**
 * A short-lived sign-up, first-login profile or password reset session (challazo-backend's
 * verification_sessions). Its id is the session_id the client sends back.
 */
@Entity
@Table(name = "verification_sessions")
public class VerificationSession extends BaseEntity {

    public static final String PURPOSE_REGISTER = "register";
    public static final String PURPOSE_STAFF_PROFILE = "staff_profile";
    public static final String PURPOSE_STUDENT_PROFILE = "student_profile";
    /** Forgot password. user_id is the account; the email is the account's email. */
    public static final String PURPOSE_PASSWORD_RESET = "password_reset";
    /** "Verify your account" for a released user. user_id is the account; the email is the account's email. */
    public static final String PURPOSE_ACCOUNT = "account_verification";

    @Column(nullable = false, length = 30)
    private String purpose;

    @Column(nullable = false, length = 20)
    private String role;

    @Column(name = "user_id")
    private UUID userId;

    @Column(length = 320)
    private String email;

    @Column(name = "email_verified", nullable = false)
    private boolean emailVerified;

    @Column(name = "code_hash", length = 64)
    private String codeHash;

    @Column(name = "code_expires_at")
    private Instant codeExpiresAt;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "last_sent_at")
    private Instant lastSentAt;

    @Column(length = 20)
    private String phone;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    protected VerificationSession() {
    }

    public VerificationSession(String purpose, String role, UUID userId, String email, String phone, Instant expiresAt) {
        this.purpose = purpose;
        this.role = role;
        this.userId = userId;
        this.email = email;
        this.phone = phone;
        this.expiresAt = expiresAt;
    }

    /** A new email (or a changed one) has to be verified again. */
    public void resetEmailVerification() {
        emailVerified = false;
        clearCode();
        attempts = 0;
        lastSentAt = null;
    }

    public void clearCode() {
        codeHash = null;
        codeExpiresAt = null;
    }

    public String getPurpose() {
        return purpose;
    }

    public String getRole() {
        return role;
    }

    public UUID getUserId() {
        return userId;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public boolean isEmailVerified() {
        return emailVerified;
    }

    public void setEmailVerified(boolean emailVerified) {
        this.emailVerified = emailVerified;
    }

    public String getCodeHash() {
        return codeHash;
    }

    public void setCodeHash(String codeHash) {
        this.codeHash = codeHash;
    }

    public Instant getCodeExpiresAt() {
        return codeExpiresAt;
    }

    public void setCodeExpiresAt(Instant codeExpiresAt) {
        this.codeExpiresAt = codeExpiresAt;
    }

    public int getAttempts() {
        return attempts;
    }

    public void setAttempts(int attempts) {
        this.attempts = attempts;
    }

    public Instant getLastSentAt() {
        return lastSentAt;
    }

    public void setLastSentAt(Instant lastSentAt) {
        this.lastSentAt = lastSentAt;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }
}
