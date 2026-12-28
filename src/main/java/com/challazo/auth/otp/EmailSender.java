package com.challazo.auth.otp;

/** Sends the OTP email. Tests replace it with one that keeps the codes. */
public interface EmailSender {

    /** Sign-up and profile email verification. */
    void sendVerificationCode(String toEmail, String code);

    /** Forgot password. */
    void sendPasswordResetCode(String toEmail, String code);
}
