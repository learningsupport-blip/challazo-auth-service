package com.challazo.auth.settings;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import com.challazo.auth.common.AppException;
import com.challazo.auth.user.User;
import com.challazo.auth.user.UserRepository;

/**
 * The Super Admin's Profile Password: a second password, never used to sign in, that confirms
 * dangerous actions such as Reset Database (challazo-backend's app_settings/security).
 * Stored in app_settings under "profile_password" as a BCrypt hash. A hash copied from
 * challazo-backend is kept under "legacy" until its first right answer, which replaces it with
 * BCrypt. Wrong answers are counted under "profile_password_attempts". The plain password is
 * never stored or logged.
 */
@Service
@Transactional(noRollbackFor = AppException.class)
public class ProfilePasswordService {

    static final String KEY = "profile_password";
    static final String ATTEMPTS_KEY = "profile_password_attempts";
    static final String DEFAULT_PASSWORD = "12345678";
    static final int MIN_LENGTH = 6;
    static final int MAX_LENGTH = 128;
    /** BCrypt only reads the first 72 bytes, so a longer password is refused rather than cut. */
    static final int MAX_BYTES = 72;
    static final int MAX_WRONG = 5;
    static final Duration WINDOW = Duration.ofMinutes(15);

    /** The stored value. hash is null while only a legacy hash is held. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Stored(String hash, boolean isDefault, Legacy legacy) {
    }

    /** challazo-backend's PBKDF2 hash. */
    record Legacy(String salt, String hash, int iterations) {
    }

    /** Wrong answers since windowStartedAt. */
    record Attempts(int count, Instant windowStartedAt) {
    }

    public record Status(boolean configured, boolean isDefault) {
    }

    private final AppSettingsRepository settings;
    private final PasswordEncoder passwordEncoder;
    private final UserRepository users;
    private final JsonMapper json;
    private final Clock clock;

    public ProfilePasswordService(AppSettingsRepository settings, PasswordEncoder passwordEncoder,
            UserRepository users, JsonMapper json, Clock clock) {
        this.settings = settings;
        this.passwordEncoder = passwordEncoder;
        this.users = users;
        this.json = json;
        this.clock = clock;
    }

    /** Stores the default 12345678 when there is no Profile Password. True when it did. */
    public boolean ensureDefault() {
        Stored value = new Stored(passwordEncoder.encode(DEFAULT_PASSWORD), true, null);
        return settings.insertIfMissing(KEY, json.writeValueAsString(value));
    }

    @Transactional(readOnly = true)
    public Status status() {
        return read(settings.findJson(KEY))
                .map(stored -> new Status(stored.hash() != null || stored.legacy() != null, stored.isDefault()))
                .orElse(new Status(false, false));
    }

    /** Checks the password. 429 PROFILE_PASSWORD_LOCKED after too many wrong answers. */
    public boolean verify(String password) {
        Stored stored = lockStored();
        checkNotLocked();
        if (!matches(stored, password)) {
            countWrong();
            return false;
        }
        settings.delete(ATTEMPTS_KEY);
        if (stored.legacy() != null && fitsBcrypt(password)) {
            save(new Stored(passwordEncoder.encode(password), stored.isDefault(), null), null);
        }
        return true;
    }

    /**
     * Replaces the password after checking the current one. 400 PROFILE_PASSWORD_INCORRECT (a wrong
     * answer) or 400 PROFILE_PASSWORD_INVALID for a new password of the wrong length.
     */
    public Status change(String currentPassword, String newPassword, String changedBy) {
        Stored stored = lockStored();
        checkNotLocked();
        if (!matches(stored, currentPassword)) {
            countWrong();
            throw new AppException(HttpStatus.BAD_REQUEST, "PROFILE_PASSWORD_INCORRECT",
                    "Current profile password is incorrect");
        }
        settings.delete(ATTEMPTS_KEY);
        checkNewPassword(newPassword);
        save(new Stored(passwordEncoder.encode(newPassword), false, null), updatedBy(changedBy));
        return new Status(true, false);
    }

    /**
     * One-time copy of challazo-backend's hash. 409 PROFILE_PASSWORD_ALREADY_SET once a
     * password other than the default is stored.
     */
    public void importLegacy(String salt, String hash, int iterations, boolean isDefault) {
        Optional<Stored> stored = read(settings.findJsonForUpdate(KEY));
        if (stored.isPresent() && !stored.get().isDefault()) {
            throw new AppException(HttpStatus.CONFLICT, "PROFILE_PASSWORD_ALREADY_SET",
                    "The profile password has already been changed here");
        }
        save(new Stored(null, isDefault, new Legacy(salt, hash, iterations)), null);
    }

    private Stored lockStored() {
        Optional<Stored> stored = read(settings.findJsonForUpdate(KEY));
        if (stored.isPresent()) {
            return stored.get();
        }
        ensureDefault();
        return read(settings.findJsonForUpdate(KEY)).orElseThrow();
    }

    private boolean matches(Stored stored, String password) {
        if (password == null) {
            return false;
        }
        Legacy legacy = stored.legacy();
        if (legacy != null) {
            return LegacyProfilePasswordHash.matches(password, legacy.salt(), legacy.iterations(), legacy.hash());
        }
        return stored.hash() != null && fitsBcrypt(password) && passwordEncoder.matches(password, stored.hash());
    }

    private static boolean fitsBcrypt(String password) {
        return password.getBytes(StandardCharsets.UTF_8).length <= MAX_BYTES;
    }

    private static void checkNewPassword(String password) {
        if (password == null || password.length() < MIN_LENGTH) {
            throw invalid("Profile password must be at least " + MIN_LENGTH + " characters");
        }
        if (password.length() > MAX_LENGTH || !fitsBcrypt(password)) {
            throw invalid("Profile password is too long");
        }
    }

    private static AppException invalid(String message) {
        return new AppException(HttpStatus.BAD_REQUEST, "PROFILE_PASSWORD_INVALID", message);
    }

    private Optional<Attempts> currentAttempts() {
        Instant now = clock.instant();
        return settings.findJson(ATTEMPTS_KEY)
                .map(value -> json.readValue(value, Attempts.class))
                .filter(attempts -> attempts.windowStartedAt() != null
                        && now.isBefore(attempts.windowStartedAt().plus(WINDOW)));
    }

    private void checkNotLocked() {
        Optional<Attempts> attempts = currentAttempts();
        if (attempts.isPresent() && attempts.get().count() >= MAX_WRONG) {
            Duration left = Duration.between(clock.instant(), attempts.get().windowStartedAt().plus(WINDOW));
            long minutes = Math.max(1, (left.toSeconds() + 59) / 60);
            throw new AppException(HttpStatus.TOO_MANY_REQUESTS, "PROFILE_PASSWORD_LOCKED",
                    "Too many wrong profile passwords. Try again in " + minutes + " minute"
                            + (minutes == 1 ? "" : "s"));
        }
    }

    private void countWrong() {
        Attempts next = currentAttempts()
                .map(attempts -> new Attempts(attempts.count() + 1, attempts.windowStartedAt()))
                .orElse(new Attempts(1, clock.instant()));
        settings.saveJson(ATTEMPTS_KEY, json.writeValueAsString(next), null);
    }

    private void save(Stored value, UUID updatedBy) {
        settings.saveJson(KEY, json.writeValueAsString(value), updatedBy);
    }

    private Optional<Stored> read(Optional<String> value) {
        return value.map(text -> json.readValue(text, Stored.class));
    }

    /** changed_by as an account here: its id, or the challazo-backend uid it was copied from. */
    private UUID updatedBy(String changedBy) {
        if (changedBy == null || changedBy.isBlank()) {
            return null;
        }
        String value = changedBy.strip();
        try {
            UUID id = UUID.fromString(value);
            if (users.existsById(id)) {
                return id;
            }
        } catch (IllegalArgumentException notAUuid) {
            // Not this service's id; try the old uid below.
        }
        return users.findByLegacyUid(value).map(User::getId).orElse(null);
    }
}
