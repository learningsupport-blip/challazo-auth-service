package com.challazo.auth.otp;

/** Sends the OTP email. Tests replace it with one that keeps the codes. */
public interface EmailSender {

    void sendVerificationCode(String toEmail, String code);
}
