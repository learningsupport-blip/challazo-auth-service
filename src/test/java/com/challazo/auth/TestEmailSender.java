package com.challazo.auth;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.challazo.auth.otp.EmailSender;

/** Remembers the last code sent to each address instead of sending email. */
public class TestEmailSender implements EmailSender {

    private final Map<String, String> lastCodes = new ConcurrentHashMap<>();

    @Override
    public void sendVerificationCode(String to, String code) {
        lastCodes.put(to, code);
    }

    public String lastCode(String to) {
        return lastCodes.get(to);
    }
}
