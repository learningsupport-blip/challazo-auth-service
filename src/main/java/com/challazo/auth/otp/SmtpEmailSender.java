package com.challazo.auth.otp;

import java.io.UnsupportedEncodingException;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

import com.challazo.auth.common.AppException;

/** Plain-text OTP email over SMTP: Mailpit locally, Brevo in production (SMTP_* env vars). */
@Component
public class SmtpEmailSender implements EmailSender {

    static final String SUBJECT = "Your Challazo verification code";
    static final String BODY = """
            Your Challazo verification code is: %s

            This code expires in 10 minutes.
            If you didn't request it, you can ignore this email.
            """;
    static final String RESET_SUBJECT = "Your Challazo password reset code";
    static final String RESET_BODY = """
            Your Challazo password reset code is: %s

            This code expires in 10 minutes.
            If you didn't ask to reset your password, you can ignore this email. Your password has not changed.
            """;

    private static final Logger log = LoggerFactory.getLogger(SmtpEmailSender.class);

    private final JavaMailSender mail;
    private final String from;
    private final String fromName;
    private final boolean logOtp;

    public SmtpEmailSender(JavaMailSender mail,
            @Value("${app.mail.from}") String from,
            @Value("${app.mail.from-name}") String fromName,
            @Value("${app.mail.log-otp:false}") boolean logOtp) {
        this.mail = mail;
        this.from = from;
        this.fromName = fromName;
        this.logOtp = logOtp;
    }

    @Override
    public void sendVerificationCode(String toEmail, String code) {
        send(toEmail, code, SUBJECT, BODY);
    }

    @Override
    public void sendPasswordResetCode(String toEmail, String code) {
        send(toEmail, code, RESET_SUBJECT, RESET_BODY);
    }

    private void send(String toEmail, String code, String subject, String body) {
        if (logOtp) {
            log.info("OTP for {}: {} (app.mail.log-otp is on; local development only)", toEmail, code);
        }
        try {
            MimeMessage message = mail.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, "UTF-8");
            helper.setFrom(new InternetAddress(from, fromName, "UTF-8"));
            helper.setTo(toEmail);
            helper.setSubject(subject);
            helper.setText(body.formatted(code));
            mail.send(message);
        } catch (MailException | MessagingException | UnsupportedEncodingException e) {
            log.error("Could not send the verification email", e);
            throw new AppException(HttpStatus.SERVICE_UNAVAILABLE, "EMAIL_SEND_FAILED",
                    "Could not send the verification email. Try again later.");
        }
    }
}
