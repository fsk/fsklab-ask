package codes.fsk.ask.auth;

import codes.fsk.ask.common.ApiException;
import codes.fsk.ask.common.CryptoUtils;
import codes.fsk.ask.config.AppProperties;
import codes.fsk.ask.mail.EmailOutboxService;
import codes.fsk.ask.mail.EmailQuotaService;
import codes.fsk.ask.mail.EmailRequestLimiter;
import codes.fsk.ask.mail.EmailTemplates;
import codes.fsk.ask.conversation.DatabaseLocks;
import codes.fsk.ask.profile.ProfileRepository;
import codes.fsk.ask.profile.ProfileService;
import codes.fsk.ask.profile.UsernamePolicy;
import codes.fsk.ask.user.UserAccount;
import codes.fsk.ask.user.UserRepository;
import jakarta.persistence.EntityManager;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class EmailAccountService {

    public static final String RESET_RESPONSE =
            "Eğer bu e-posta adresine kayıtlı bir hesap varsa, şifre sıfırlama bağlantısı gönderilecektir.";
    public static final String VERIFICATION_RESPONSE =
            "E-posta adresine bir doğrulama bağlantısı gönderdik. Hesabını oluşturmak için gelen kutunu kontrol et.";
    public static final String RESEND_RESPONSE =
            "Eğer bu e-posta adresi doğrulama bekliyorsa, yeni bir doğrulama bağlantısı gönderilecektir.";

    private static final Duration VERIFICATION_TTL = Duration.ofHours(24);
    private static final Duration RESET_TTL = Duration.ofMinutes(15);
    private static final String VERIFICATION = "EMAIL_VERIFICATION";
    private static final String RESET = "PASSWORD_RESET";

    private final JdbcTemplate jdbc;
    private final EntityManager entityManager;
    private final UserRepository users;
    private final ProfileRepository profiles;
    private final ProfileService profileService;
    private final DatabaseLocks locks;
    private final AppProperties properties;
    private final EmailOutboxService outbox;
    private final EmailTemplates templates;
    private final EmailRequestLimiter limiter;
    private final EmailQuotaService quota;
    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
    private final String dummyHash = passwordEncoder.encode(UUID.randomUUID().toString());

    public record TokenStatus(String status, String username) {
        public TokenStatus(String status) {
            this(status, null);
        }
    }

    public record CreatedAccount(UUID userId) {}

    @Transactional
    public Map<String, Object> register(String email, String username, String ipKey) {
        enforceIp(ipKey);
        String normalizedUsername = requireUsername(username);
        lockEmail(email);
        boolean emailTaken = users.findActiveByEmail(email).isPresent();
        if (emailTaken) {
            throw ApiException.conflict("EMAIL_TAKEN", "Bu e-posta adresiyle zaten bir hesap var. Giriş yapabilirsin.");
        }
        if (profiles.existsByUsernameNormalized(normalizedUsername)) {
            throw usernameTaken();
        }
        String emailKey = limiter.emailKey("verification", email);
        boolean allowed = limiter.allowEmail("verification-email", emailKey);
        Instant now = Instant.now();
        UUID pendingId = UUID.randomUUID();
        jdbc.update("""
                insert into pending_registrations (id, email, name, username, created_at, expires_at)
                values (?, ?, ?, ?, ?, ?)
                """, pendingId, email, normalizedUsername, normalizedUsername, Timestamp.from(now),
                Timestamp.from(now.plus(VERIFICATION_TTL)));
        if (allowed && !quota.exhausted(EmailQuotaService.VERIFICATION)) {
            issueVerification(pendingId, email, now);
        }
        return Map.of(
                "verificationRequired", true,
                "email", email,
                "message", VERIFICATION_RESPONSE);
    }

    @Transactional
    public Map<String, String> resendVerification(String email, String ipKey) {
        enforceIp(ipKey);
        lockEmail(email);
        boolean allowed = limiter.allowEmail("verification-email", limiter.emailKey("verification", email));
        boolean registered = users.findActiveByEmail(email).isPresent();
        if (allowed && !registered && !quota.exhausted(EmailQuotaService.VERIFICATION)) {
            Pending pending = latestPending(email);
            Instant now = Instant.now();
            if (pending != null) {
                jdbc.update("""
                        update pending_registrations
                        set expires_at = ?
                        where id = ? and completed_at is null
                        """, Timestamp.from(now.plus(VERIFICATION_TTL)), pending.id());
                jdbc.update("""
                        update auth_tokens
                        set invalidated_at = ?
                        where pending_registration_id = ? and consumed_at is null and invalidated_at is null
                        """, Timestamp.from(now), pending.id());
                issueVerification(pending.id(), email, now);
            }
        }
        passwordEncoder.matches("timing-equalizer", dummyHash);
        return Map.of("message", RESEND_RESPONSE);
    }

    @Transactional(readOnly = true)
    public TokenStatus verificationStatus(String token) {
        return status(token, VERIFICATION);
    }

    @Transactional(readOnly = true)
    public TokenStatus resetStatus(String token) {
        return status(token, RESET);
    }

    @Transactional
    public CreatedAccount confirmVerification(String token, String username, String password,
                                              String passwordConfirmation) {
        validateNewPassword(password, passwordConfirmation);
        TokenRow row = findToken(token, VERIFICATION);
        if (row == null) {
            throw invalidToken();
        }
        Pending pending = pendingById(row.pendingId());
        if (pending == null) {
            throw invalidToken();
        }
        lockEmail(pending.email());
        row = findToken(token, VERIFICATION);
        checkUsable(row, VERIFICATION);
        pending = pendingById(row.pendingId());
        if (pending == null || pending.completed()) {
            throw consumedToken();
        }

        String requestedUsername = username == null || username.isBlank() ? pending.username() : username;
        String normalizedUsername = requireUsername(requestedUsername);
        locks.lockUsername(normalizedUsername);

        boolean emailTaken = users.findActiveByEmail(pending.email()).isPresent();
        if (emailTaken) {
            throw new ApiException(HttpStatus.CONFLICT, "EMAIL_TAKEN",
                    "Bu e-posta adresiyle zaten bir hesap var. Giriş yapabilirsin.");
        }
        if (profiles.existsByUsernameNormalized(normalizedUsername)) {
            throw usernameTaken();
        }

        int consumed = consume(row.id());
        if (consumed != 1) {
            throw consumedToken();
        }

        String normalizedEmail = pending.email().toLowerCase(Locale.ROOT);
        String displayName = displayName(pending, normalizedUsername);
        UserAccount user = new UserAccount("local:" + UUID.randomUUID(), pending.email(), displayName, null);
        String chosenHash = passwordEncoder.encode(password);
        user.setPasswordHash(chosenHash);
        user.markEmailVerified();
        boolean admin = properties.adminEmailSet().contains(normalizedEmail);
        user.setRole(admin ? "ADMIN" : "USER");
        try {
            users.saveAndFlush(user);
        } catch (DataIntegrityViolationException ex) {
            throw ApiException.conflict("EMAIL_TAKEN", "Bu e-posta adresiyle zaten bir hesap var. Giriş yapabilirsin.");
        }

        profileService.onboard(user.getId(), new ProfileService.OnboardingRequest(
                normalizedUsername, displayName, null, null));

        Instant now = Instant.now();
        jdbc.update("""
                update auth_tokens
                set invalidated_at = ?
                where purpose = 'EMAIL_VERIFICATION'
                  and consumed_at is null
                  and invalidated_at is null
                  and pending_registration_id in (
                      select id from pending_registrations where lower(email) = ?
                  )
                """, Timestamp.from(now), normalizedEmail);
        jdbc.update("""
                update pending_registrations set completed_at = ?
                where id = ? and completed_at is null
                """, Timestamp.from(now), pending.id());
        jdbc.update("""
                delete from pending_registrations
                where lower(email) = ? and id <> ? and completed_at is null
                """, normalizedEmail, pending.id());
        return new CreatedAccount(user.getId());
    }

    private String displayName(Pending pending, String username) {
        String candidate = pending.name();
        boolean legacyName = pending.username() == null;
        if (legacyName && candidate != null) {
            candidate = candidate.trim();
            if (candidate.codePointCount(0, candidate.length()) >= 2 && candidate.length() <= 50) {
                return candidate;
            }
        }
        if (username.length() >= 2) {
            return username;
        }
        return "ask kullanıcısı";
    }

    private String requireUsername(String username) {
        String error = UsernamePolicy.validationError(username);
        if (error != null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "INVALID_USERNAME", error, Map.of("username", error));
        }
        return UsernamePolicy.normalize(username);
    }

    private ApiException usernameTaken() {
        return new ApiException(HttpStatus.CONFLICT, "USERNAME_TAKEN",
                "Bu kullanıcı adı alınmış. Başka bir kullanıcı adı seçebilirsin.",
                Map.of("username", "Bu kullanıcı adı alınmış. Başka bir kullanıcı adı seçebilirsin."));
    }

    @Transactional
    public Map<String, String> requestPasswordReset(String email, String ipKey) {
        enforceIp(ipKey);
        lockEmail(email);
        boolean allowed = limiter.allowEmail("password-reset", limiter.emailKey("reset", email));
        UserAccount user = users.findActiveByEmail(email).orElse(null);
        boolean eligible = user != null && user.isEmailVerified() && user.getEmail() != null;
        if (user != null && user.getPasswordHash() != null) {
            passwordEncoder.matches("timing-equalizer", user.getPasswordHash());
        } else {
            passwordEncoder.matches("timing-equalizer", dummyHash);
        }
        if (allowed && eligible && !quota.exhausted(EmailQuotaService.PASSWORD_RESET)) {
            Instant now = Instant.now();
            jdbc.update("""
                    update auth_tokens
                    set invalidated_at = ?
                    where user_id = ? and purpose = 'PASSWORD_RESET'
                      and consumed_at is null and invalidated_at is null
                    """, Timestamp.from(now), user.getId());
            String token = CryptoUtils.randomToken(32);
            UUID tokenId = UUID.randomUUID();
            jdbc.update("""
                    insert into auth_tokens (id, user_id, token_hash, purpose, created_at, expires_at)
                    values (?, ?, ?, 'PASSWORD_RESET', ?, ?)
                    """, tokenId, user.getId(), CryptoUtils.sha256(token), Timestamp.from(now),
                    Timestamp.from(now.plus(RESET_TTL)));
            String link = properties.baseUrl() + "/sifre-sifirla#token=" + token;
            outbox.enqueue(RESET, "reset:" + tokenId, templates.passwordReset(user.getEmail(), link));
        }
        return Map.of("message", RESET_RESPONSE);
    }

    @Transactional
    public void resetPassword(String token, String password, String passwordConfirmation) {
        validateNewPassword(password, passwordConfirmation);
        TokenRow row = findToken(token, RESET);
        if (row == null) {
            throw invalidToken();
        }
        UserAccount user = users.findLockedById(row.userId()).orElse(null);
        if (user == null || user.isDeleted() || !user.isEmailVerified()) {
            throw invalidToken();
        }
        TokenRow current = findToken(token, RESET);
        checkUsable(current, RESET);
        int consumed = consume(current.id());
        if (consumed != 1) {
            throw consumedToken();
        }
        String passwordHash = passwordEncoder.encode(password);
        user.setPasswordHash(passwordHash);
        user.invalidateSessions();
        users.saveAndFlush(user);
        Instant now = Instant.now();
        jdbc.update("""
                update auth_tokens
                set invalidated_at = ?
                where user_id = ? and purpose = 'PASSWORD_RESET'
                  and consumed_at is null and invalidated_at is null
                """, Timestamp.from(now), user.getId());
    }

    private void issueVerification(UUID pendingId, String email, Instant now) {
        String token = CryptoUtils.randomToken(32);
        UUID tokenId = UUID.randomUUID();
        jdbc.update("""
                insert into auth_tokens (id, pending_registration_id, token_hash, purpose, created_at, expires_at)
                values (?, ?, ?, 'EMAIL_VERIFICATION', ?, ?)
                """, tokenId, pendingId, CryptoUtils.sha256(token), Timestamp.from(now),
                Timestamp.from(now.plus(VERIFICATION_TTL)));
        String link = properties.baseUrl() + "/eposta-dogrula#token=" + token;
        outbox.enqueue(VERIFICATION, "verification:" + tokenId, templates.verification(email, link));
    }

    private TokenStatus status(String token, String purpose) {
        if (!validTokenFormat(token)) {
            return new TokenStatus("INVALID");
        }
        TokenRow row = findToken(token, purpose);
        if (row == null) {
            boolean otherPurpose = findTokenAnyPurpose(token);
            return new TokenStatus(otherPurpose ? "INVALID" : "INVALID");
        }
        if (row.consumedAt() != null) {
            return new TokenStatus("CONSUMED");
        }
        if (row.invalidatedAt() != null) {
            return new TokenStatus("CONSUMED");
        }
        if (!row.expiresAt().isAfter(Instant.now())) {
            return new TokenStatus("EXPIRED");
        }
        if (VERIFICATION.equals(purpose)) {
            Pending pending = pendingById(row.pendingId());
            if (pending == null || pending.completed()) {
                return new TokenStatus("CONSUMED");
            }
            if (users.findActiveByEmail(pending.email()).isPresent()) {
                return new TokenStatus("CONSUMED");
            }
        }
        if (VERIFICATION.equals(purpose)) {
            Pending pending = pendingById(row.pendingId());
            String username = pending == null ? null : pending.username();
            return new TokenStatus("VALID", username);
        }
        return new TokenStatus("VALID");
    }

    private void checkUsable(TokenRow row, String purpose) {
        if (row == null || !purpose.equals(row.purpose())) {
            throw invalidToken();
        }
        if (row.consumedAt() != null || row.invalidatedAt() != null) {
            throw consumedToken();
        }
        if (!row.expiresAt().isAfter(Instant.now())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "TOKEN_EXPIRED",
                    "Bu bağlantının süresi dolmuş. Yeni bir bağlantı isteyebilirsin.");
        }
    }

    private int consume(UUID id) {
        return jdbc.update("""
                update auth_tokens
                set consumed_at = ?
                where id = ? and consumed_at is null and invalidated_at is null and expires_at > ?
                """, Timestamp.from(Instant.now()), id, Timestamp.from(Instant.now()));
    }

    private TokenRow findToken(String token, String purpose) {
        if (!validTokenFormat(token)) {
            return null;
        }
        return jdbc.query("""
                select id, user_id, pending_registration_id, purpose, expires_at, consumed_at, invalidated_at
                from auth_tokens
                where token_hash = ? and purpose = ?
                """, rs -> {
            if (!rs.next()) {
                return null;
            }
            Timestamp consumed = rs.getTimestamp("consumed_at");
            Timestamp invalidated = rs.getTimestamp("invalidated_at");
            return new TokenRow(
                    rs.getObject("id", UUID.class),
                    rs.getObject("user_id", UUID.class),
                    rs.getObject("pending_registration_id", UUID.class),
                    rs.getString("purpose"),
                    rs.getTimestamp("expires_at").toInstant(),
                    consumed == null ? null : consumed.toInstant(),
                    invalidated == null ? null : invalidated.toInstant());
        }, CryptoUtils.sha256(token), purpose);
    }

    private boolean findTokenAnyPurpose(String token) {
        Integer count = jdbc.queryForObject("select count(*) from auth_tokens where token_hash = ?",
                Integer.class, CryptoUtils.sha256(token));
        return count != null && count > 0;
    }

    private Pending latestPending(String email) {
        return jdbc.query("""
                select id, email, name, username, expires_at, completed_at
                from pending_registrations
                where lower(email) = ? and completed_at is null
                order by created_at desc
                limit 1
                """, rs -> rs.next() ? mapPending(rs) : null, email.toLowerCase(Locale.ROOT));
    }

    private Pending pendingById(UUID id) {
        if (id == null) {
            return null;
        }
        return jdbc.query("""
                select id, email, name, username, expires_at, completed_at
                from pending_registrations
                where id = ?
                """, rs -> rs.next() ? mapPending(rs) : null, id);
    }

    private Pending mapPending(java.sql.ResultSet rs) throws java.sql.SQLException {
        Timestamp completed = rs.getTimestamp("completed_at");
        return new Pending(
                rs.getObject("id", UUID.class),
                rs.getString("email"),
                rs.getString("name"),
                rs.getString("username"),
                rs.getTimestamp("expires_at").toInstant(),
                completed != null);
    }

    private void validateNewPassword(String password, String confirmation) {
        String value = password == null ? "" : password;
        int bytes = value.getBytes(StandardCharsets.UTF_8).length;
        boolean invalidPassword = value.length() < 8 || bytes > 72;
        if (invalidPassword) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                    "Şifre en az 8 karakter olmalı ve 72 baytı aşmamalı.",
                    Map.of("password", "Şifre en az 8 karakter olmalı ve 72 baytı aşmamalı."));
        }
        boolean mismatch = confirmation == null || !value.equals(confirmation);
        if (mismatch) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                    "Şifreler eşleşmiyor.",
                    Map.of("passwordConfirmation", "Şifreler eşleşmiyor."));
        }
    }

    private boolean validTokenFormat(String token) {
        return token != null && token.length() >= 32 && token.length() <= 128 && token.matches("^[A-Za-z0-9_-]+$");
    }

    private void enforceIp(String ipKey) {
        boolean allowed = limiter.allowIp(ipKey);
        if (!allowed) {
            throw ApiException.tooMany("Çok fazla istek gönderdin. Lütfen biraz bekleyip tekrar dene.");
        }
    }

    private void lockEmail(String email) {
        String key = "email-account:" + email.toLowerCase(Locale.ROOT);
        entityManager.createNativeQuery("select pg_advisory_xact_lock(hashtextextended(cast(:key as text), 0))")
                .setParameter("key", key)
                .getSingleResult();
    }

    private ApiException invalidToken() {
        return ApiException.badRequest("TOKEN_INVALID", "Bu bağlantı geçersiz. Yeni bir bağlantı isteyebilirsin.");
    }

    private ApiException consumedToken() {
        return ApiException.badRequest("TOKEN_USED", "Bu bağlantı daha önce kullanılmış. Yeni bir bağlantı isteyebilirsin.");
    }

    private record TokenRow(
            UUID id,
            UUID userId,
            UUID pendingId,
            String purpose,
            Instant expiresAt,
            Instant consumedAt,
            Instant invalidatedAt
    ) {}

    private record Pending(
            UUID id,
            String email,
            String name,
            String username,
            Instant expiresAt,
            boolean completed
    ) {}
}
