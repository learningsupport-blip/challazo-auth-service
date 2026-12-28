package com.challazo.auth;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.challazo.auth.otp.EmailSender;

/** Remembers the last code sent to each address, and which kind of email it was, instead of sending email. */
public class TestEmailSender implements EmailSender {

    public enum Kind { VERIFICATION, PASSWORD_RESET }

    private final Map<String, String> lastCodes = new ConcurrentHashMap<>();
    private final Map<String, Kind> lastKinds = new ConcurrentHashMap<>();

    @Override
    public void sendVerificationCode(String to, String code) {
        lastCodes.put(to, code);
        lastKinds.put(to, Kind.VERIFICATION);
    }

    @Override
    public void sendPasswordResetCode(String to, String code) {
        lastCodes.put(to, code);
        lastKinds.put(to, Kind.PASSWORD_RESET);
    }

    public String lastCode(String to) {
        return lastCodes.get(to);
    }

    public Kind lastKind(String to) {
        return lastKinds.get(to);
    }
}
