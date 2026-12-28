package com.challazo.auth.otp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.javamail.JavaMailSender;

/** Subjects and text of the two OTP emails. */
class SmtpEmailSenderTest {

    MimeMessage sent(boolean reset) throws Exception {
        JavaMailSender mail = mock(JavaMailSender.class);
        when(mail.createMimeMessage()).thenReturn(new MimeMessage((Session) null));
        SmtpEmailSender sender = new SmtpEmailSender(mail, "noreply@example.com", "Challazo", false);
        if (reset) {
            sender.sendPasswordResetCode("asha@example.com", "123456");
        } else {
            sender.sendVerificationCode("asha@example.com", "123456");
        }
        ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mail).send(captor.capture());
        return captor.getValue();
    }

    @Test
    void verificationEmail() throws Exception {
        MimeMessage message = sent(false);
        assertThat(message.getSubject()).isEqualTo("Your Challazo verification code");
        assertThat((String) message.getContent()).contains("Your Challazo verification code is: 123456")
                .doesNotContain("Drop");
    }

    @Test
    void passwordResetEmail() throws Exception {
        MimeMessage message = sent(true);
        assertThat(message.getSubject()).isEqualTo("Your Challazo password reset code");
        assertThat((String) message.getContent()).contains("Your Challazo password reset code is: 123456")
                .contains("If you didn't ask to reset your password");
    }
}
