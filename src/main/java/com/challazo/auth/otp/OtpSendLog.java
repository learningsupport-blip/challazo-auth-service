package com.challazo.auth.otp;

import java.time.Instant;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Every OTP email sent, for the per-email hourly limit. */
@Repository
public class OtpSendLog {

    private final JdbcTemplate jdbc;

    public OtpSendLog(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public int countSince(String email, Instant since) {
        Integer count = jdbc.queryForObject(
                "SELECT count(*) FROM otp_send_log WHERE email = ? AND sent_at >= ?",
                Integer.class, email, java.sql.Timestamp.from(since));
        return count == null ? 0 : count;
    }

    /** When the last code went to this email, or null. */
    public Instant lastSentAt(String email) {
        java.sql.Timestamp last = jdbc.queryForObject(
                "SELECT max(sent_at) FROM otp_send_log WHERE email = ?", java.sql.Timestamp.class, email);
        return last == null ? null : last.toInstant();
    }

    public void record(String email, Instant at) {
        jdbc.update("INSERT INTO otp_send_log (email, sent_at) VALUES (?, ?)", email, java.sql.Timestamp.from(at));
    }

    public int deleteBefore(Instant cutoff) {
        return jdbc.update("DELETE FROM otp_send_log WHERE sent_at < ?", java.sql.Timestamp.from(cutoff));
    }
}
