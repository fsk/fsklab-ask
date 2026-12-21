package codes.fsk.ask;

import static org.assertj.core.api.Assertions.assertThat;

import codes.fsk.ask.mail.EmailQuotaService;
import codes.fsk.ask.support.PostgresIntegrationTest;
import codes.fsk.ask.support.TestClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

class EmailVerificationIntegrationTest extends PostgresIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired EmailQuotaService quota;

    @BeforeEach
    void resetLimits() {
        jdbc.update("delete from email_request_events");
        jdbc.update("delete from email_quota_days");
    }

    private TestClient client() {
        return new TestClient(mvc, mapper);
    }

    private String email() {
        return "posta-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
    }

    private String username() {
        return "u" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    }

    private MvcResult register(TestClient client, String email, String password) throws Exception {
        return client.postRequest("/api/auth/register", Map.of("email", email, "username", username()));
    }

    private MvcResult registerWithUsername(TestClient client, String email, String username) throws Exception {
        return client.postRequest("/api/auth/register", Map.of("email", email, "username", username));
    }

    private MvcResult confirm(TestClient client, String token, String password) throws Exception {
        return client.postRequest("/api/auth/email-verification/confirm", Map.of(
                "token", token, "password", password, "passwordConfirmation", password));
    }

    private String status(TestClient client, String path, String token) throws Exception {
        return client.json(client.postRequest(path, Map.of("token", token))).get("status").asText();
    }

    private List<Integer> concurrently(int count, Callable<Integer> action) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(count);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            futures.add(pool.submit(() -> {
                start.await();
                return action.call();
            }));
        }
        start.countDown();
        List<Integer> results = new ArrayList<>();
        for (Future<Integer> future : futures) {
            results.add(future.get());
        }
        pool.shutdown();
        return results;
    }

    @Test
    void registrationStaysPendingUntilExplicitVerification() throws Exception {
        TestClient user = client();
        String email = email();
        MvcResult registration = register(user, email, "kayit-sifresi-1");
        assertThat(registration.getResponse().getStatus()).isEqualTo(201);
        assertThat(user.json(registration).get("verificationRequired").asBoolean()).isTrue();
        assertThat(user.json(registration).get("message").asText()).isEqualTo(
                "E-posta adresine bir doğrulama bağlantısı gönderdik. Hesabını oluşturmak için gelen kutunu kontrol et.");
        assertThat(registration.getResponse().getContentAsString()).doesNotContain("token");

        assertThat(jdbc.queryForObject("select count(*) from users where lower(email) = ?", Integer.class, email)).isZero();
        assertThat(user.json(user.getRequest("/api/auth/me")).get("authenticated").asBoolean()).isFalse();
        assertThat(jdbc.queryForObject("""
                select count(*) from information_schema.columns
                where table_name = 'pending_registrations' and column_name = 'password_hash'
                """, Integer.class)).isZero();
        assertThat(jdbc.queryForObject("""
                select count(*) from pending_registrations where lower(email) = ? and username is not null
                """, Integer.class, email)).isEqualTo(1);

        MvcResult pendingLogin = user.postRequest("/api/auth/login", Map.of("email", email, "password", "kayit-sifresi-1"));
        MvcResult unknownLogin = client().postRequest("/api/auth/login", Map.of("email", email(), "password", "kayit-sifresi-1"));
        assertThat(pendingLogin.getResponse().getStatus()).isEqualTo(401);
        assertThat(pendingLogin.getResponse().getContentAsString()).isEqualTo(unknownLogin.getResponse().getContentAsString());

        String token = EmailTestSupport.latestToken(user, email, "EMAIL_VERIFICATION");
        assertThat(token).hasSize(43);
        String storedHash = jdbc.queryForObject("""
                select token_hash from auth_tokens where purpose = 'EMAIL_VERIFICATION' order by created_at desc limit 1
                """, String.class);
        assertThat(storedHash).isNotEqualTo(token).hasSize(64);

        MvcResult getPage = user.getRequest("/eposta-dogrula");
        assertThat(getPage.getResponse().getStatus()).isEqualTo(200);
        assertThat(status(user, "/api/auth/email-verification/status", token)).isEqualTo("VALID");

        MvcResult confirmed = confirm(user, token, "sahip-sifresi-1");
        assertThat(confirmed.getResponse().getStatus()).isEqualTo(200);
        assertThat(user.json(confirmed).get("authenticated").asBoolean()).isTrue();
        assertThat(user.json(confirmed).get("onboarded").asBoolean()).isTrue();
        assertThat(user.json(user.getRequest("/api/auth/me")).get("authenticated").asBoolean()).isTrue();
        assertThat(jdbc.queryForObject("""
                select count(*) from users where lower(email) = ? and email_verified_at is not null
                """, Integer.class, email)).isEqualTo(1);

        MvcResult attackerPassword = client().postRequest("/api/auth/login", Map.of("email", email, "password", "kayit-sifresi-1"));
        assertThat(attackerPassword.getResponse().getStatus()).isEqualTo(401);

        MvcResult login = client().postRequest("/api/auth/login", Map.of("email", email, "password", "sahip-sifresi-1"));
        assertThat(login.getResponse().getStatus()).isEqualTo(200);

        assertThat(status(user, "/api/auth/email-verification/status", token)).isEqualTo("CONSUMED");
        MvcResult reused = confirm(client(), token, "baska-sifre-1");
        assertThat(reused.getResponse().getStatus()).isEqualTo(400);
        assertThat(client().json(reused).get("code").asText()).isEqualTo("TOKEN_USED");
    }

    @Test
    void pendingRegistrationDoesNotReserveEmailAndOwnerChoosesPassword() throws Exception {
        String email = email();
        TestClient attacker = client();
        assertThat(register(attacker, email, "saldirgan-sifre").getResponse().getStatus()).isEqualTo(201);
        String attackerToken = EmailTestSupport.latestToken(attacker, email, "EMAIL_VERIFICATION");

        TestClient owner = client();
        assertThat(register(owner, email, "sahip-kayit-sifre").getResponse().getStatus()).isEqualTo(201);

        jdbc.update("update email_request_events set created_at = created_at - interval '2 minutes'");
        MvcResult resend = owner.postRequest("/api/auth/email-verification/resend", Map.of("email", email));
        assertThat(resend.getResponse().getStatus()).isEqualTo(200);

        MvcResult confirmed = confirm(owner, attackerToken, "sahibin-sectigi-sifre");
        assertThat(confirmed.getResponse().getStatus()).isEqualTo(200);
        assertThat(client().postRequest("/api/auth/login", Map.of("email", email, "password", "saldirgan-sifre"))
                .getResponse().getStatus()).isEqualTo(401);
        assertThat(client().postRequest("/api/auth/login", Map.of("email", email, "password", "sahibin-sectigi-sifre"))
                .getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void expiredPendingRegistrationCanBeRecoveredByResend() throws Exception {
        String email = email();
        TestClient user = client();
        register(user, email, "ilk-sifre-123");
        String oldToken = EmailTestSupport.latestToken(user, email, "EMAIL_VERIFICATION");
        jdbc.update("update auth_tokens set expires_at = now() - interval '1 minute' where purpose = 'EMAIL_VERIFICATION'");
        jdbc.update("update pending_registrations set expires_at = now() - interval '1 minute' where lower(email) = ?", email);
        jdbc.update("update email_request_events set created_at = created_at - interval '2 minutes'");

        assertThat(status(user, "/api/auth/email-verification/status", oldToken)).isEqualTo("EXPIRED");
        MvcResult expired = confirm(user, oldToken, "yeni-sifre-123");
        assertThat(user.json(expired).get("code").asText()).isEqualTo("TOKEN_EXPIRED");

        assertThat(user.postRequest("/api/auth/email-verification/resend", Map.of("email", email)).getResponse().getStatus()).isEqualTo(200);
        String renewed = EmailTestSupport.latestToken(user, email, "EMAIL_VERIFICATION");
        assertThat(renewed).isNotEqualTo(oldToken);
        assertThat(confirm(user, renewed, "yeni-sifre-123").getResponse().getStatus()).isEqualTo(200);
        assertThat(client().postRequest("/api/auth/login", Map.of("email", email, "password", "yeni-sifre-123"))
                .getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void invalidExpiredAndConsumedVerificationTokensAreDistinguished() throws Exception {
        TestClient user = client();
        assertThat(status(user, "/api/auth/email-verification/status", "A".repeat(43))).isEqualTo("INVALID");
        MvcResult invalid = confirm(user, "A".repeat(43), "gecerli-sifre");
        assertThat(user.json(invalid).get("code").asText()).isEqualTo("TOKEN_INVALID");

        String email = email();
        register(user, email, "gecerli-sifre");
        String verification = EmailTestSupport.latestToken(user, email, "EMAIL_VERIFICATION");
        assertThat(status(user, "/api/auth/password-reset/status", verification)).isEqualTo("INVALID");
        MvcResult wrongPurpose = user.postRequest("/api/auth/password-reset/confirm", Map.of(
                "token", verification, "password", "gecerli-sifre", "passwordConfirmation", "gecerli-sifre"));
        assertThat(wrongPurpose.getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void verificationResendIsRateLimitedWithoutChangingResponse() throws Exception {
        String email = email();
        TestClient user = client();
        register(user, email, "gecerli-sifre");
        int before = EmailTestSupport.links(user, email, "EMAIL_VERIFICATION").size();

        MvcResult limited = user.postRequest("/api/auth/email-verification/resend", Map.of("email", email));
        assertThat(limited.getResponse().getStatus()).isEqualTo(200);
        assertThat(EmailTestSupport.links(user, email, "EMAIL_VERIFICATION")).hasSize(before);

        jdbc.update("update email_request_events set created_at = created_at - interval '2 minutes'");
        MvcResult resent = user.postRequest("/api/auth/email-verification/resend", Map.of("email", email));
        MvcResult unknown = client().postRequest("/api/auth/email-verification/resend", Map.of("email", email()));
        assertThat(resent.getResponse().getStatus()).isEqualTo(unknown.getResponse().getStatus());
        assertThat(resent.getResponse().getContentAsString()).isEqualTo(unknown.getResponse().getContentAsString());
        assertThat(EmailTestSupport.links(user, email, "EMAIL_VERIFICATION")).hasSize(before + 1);
    }

    @Test
    void concurrentVerificationConsumesTokenOnce() throws Exception {
        String email = email();
        TestClient user = client();
        register(user, email, "gecerli-sifre");
        String token = EmailTestSupport.latestToken(user, email, "EMAIL_VERIFICATION");

        List<Integer> statuses = concurrently(6, () -> confirm(client(), token, "ortak-sifre-1").getResponse().getStatus());
        assertThat(statuses.stream().filter(status -> status == 200)).hasSize(1);
        assertThat(statuses.stream().filter(status -> status == 400)).hasSize(5);
        assertThat(jdbc.queryForObject("select count(*) from users where lower(email) = ?", Integer.class, email)).isEqualTo(1);
    }

    @Test
    void passwordResetChangesPasswordAndInvalidatesExistingSessions() throws Exception {
        String email = email();
        TestClient owner = client();
        register(owner, email, "eski-sifre-123");
        EmailTestSupport.verify(owner, jdbc, email, "eski-sifre-123");
        assertThat(owner.postRequest("/api/auth/login", Map.of("email", email, "password", "eski-sifre-123"))
                .getResponse().getStatus()).isEqualTo(200);
        assertThat(owner.json(owner.getRequest("/api/auth/me")).get("authenticated").asBoolean()).isTrue();

        TestClient requester = client();
        MvcResult request = requester.postRequest("/api/auth/password-reset/request", Map.of("email", email));
        assertThat(request.getResponse().getStatus()).isEqualTo(200);
        assertThat(requester.json(request).get("message").asText())
                .isEqualTo("Eğer bu e-posta adresine kayıtlı bir hesap varsa, şifre sıfırlama bağlantısı gönderilecektir.");

        String token = EmailTestSupport.latestToken(requester, email, "PASSWORD_RESET");
        assertThat(status(requester, "/api/auth/email-verification/status", token)).isEqualTo("INVALID");
        MvcResult reset = requester.postRequest("/api/auth/password-reset/confirm", Map.of(
                "token", token, "password", "yeni-sifre-456", "passwordConfirmation", "yeni-sifre-456"));
        assertThat(reset.getResponse().getStatus()).isEqualTo(200);
        assertThat(requester.json(requester.getRequest("/api/auth/me")).get("authenticated").asBoolean()).isFalse();

        assertThat(owner.json(owner.getRequest("/api/auth/me")).get("authenticated").asBoolean()).isFalse();
        assertThat(client().postRequest("/api/auth/login", Map.of("email", email, "password", "eski-sifre-123"))
                .getResponse().getStatus()).isEqualTo(401);
        assertThat(client().postRequest("/api/auth/login", Map.of("email", email, "password", "yeni-sifre-456"))
                .getResponse().getStatus()).isEqualTo(200);

        MvcResult reused = requester.postRequest("/api/auth/password-reset/confirm", Map.of(
                "token", token, "password", "ucuncu-sifre", "passwordConfirmation", "ucuncu-sifre"));
        assertThat(requester.json(reused).get("code").asText()).isEqualTo("TOKEN_USED");
    }

    @Test
    void passwordResetDoesNotRevealWhetherAccountExists() throws Exception {
        String existing = email();
        TestClient owner = client();
        register(owner, existing, "eski-sifre-123");
        EmailTestSupport.verify(owner, jdbc, existing, "eski-sifre-123");

        TestClient known = client();
        TestClient unknown = client();
        long knownStart = System.nanoTime();
        MvcResult knownResult = known.postRequest("/api/auth/password-reset/request", Map.of("email", existing));
        long knownTime = System.nanoTime() - knownStart;
        long unknownStart = System.nanoTime();
        MvcResult unknownResult = unknown.postRequest("/api/auth/password-reset/request", Map.of("email", email()));
        long unknownTime = System.nanoTime() - unknownStart;

        assertThat(knownResult.getResponse().getStatus()).isEqualTo(unknownResult.getResponse().getStatus()).isEqualTo(200);
        assertThat(knownResult.getResponse().getContentAsString()).isEqualTo(unknownResult.getResponse().getContentAsString());
        assertThat(Math.abs(knownTime - unknownTime)).isLessThan(2_000_000_000L);

        Integer locked = jdbc.queryForObject("select session_version from users where lower(email) = ?", Integer.class, existing);
        assertThat(locked).isZero();
    }

    @Test
    void concurrentPasswordResetUsesTokenOnce() throws Exception {
        String email = email();
        TestClient owner = client();
        register(owner, email, "eski-sifre-123");
        EmailTestSupport.verify(owner, jdbc, email, "eski-sifre-123");
        client().postRequest("/api/auth/password-reset/request", Map.of("email", email));
        String token = EmailTestSupport.latestToken(owner, email, "PASSWORD_RESET");

        List<Integer> statuses = concurrently(6, () -> client().postRequest("/api/auth/password-reset/confirm", Map.of(
                "token", token, "password", "yeni-sifre-456", "passwordConfirmation", "yeni-sifre-456"))
                .getResponse().getStatus());
        assertThat(statuses.stream().filter(status -> status == 200)).hasSize(1);
        assertThat(jdbc.queryForObject("select session_version from users where lower(email) = ?", Integer.class, email)).isEqualTo(1);
    }

    @Test
    void expiredResetTokenIsRejectedAndWeakPasswordKeepsTokenUsable() throws Exception {
        String email = email();
        TestClient owner = client();
        register(owner, email, "eski-sifre-123");
        EmailTestSupport.verify(owner, jdbc, email, "eski-sifre-123");
        client().postRequest("/api/auth/password-reset/request", Map.of("email", email));
        String token = EmailTestSupport.latestToken(owner, email, "PASSWORD_RESET");

        MvcResult weak = owner.postRequest("/api/auth/password-reset/confirm", Map.of(
                "token", token, "password", "kisa", "passwordConfirmation", "kisa"));
        assertThat(weak.getResponse().getStatus()).isEqualTo(400);
        MvcResult mismatch = owner.postRequest("/api/auth/password-reset/confirm", Map.of(
                "token", token, "password", "yeni-sifre-456", "passwordConfirmation", "farkli-sifre"));
        assertThat(mismatch.getResponse().getStatus()).isEqualTo(400);
        assertThat(status(owner, "/api/auth/password-reset/status", token)).isEqualTo("VALID");

        jdbc.update("update auth_tokens set expires_at = now() - interval '1 minute' where purpose = 'PASSWORD_RESET'");
        assertThat(status(owner, "/api/auth/password-reset/status", token)).isEqualTo("EXPIRED");
        MvcResult expired = owner.postRequest("/api/auth/password-reset/confirm", Map.of(
                "token", token, "password", "yeni-sifre-456", "passwordConfirmation", "yeni-sifre-456"));
        assertThat(owner.json(expired).get("code").asText()).isEqualTo("TOKEN_EXPIRED");
    }

    @Test
    void passwordResetRequestsAreLimitedPerEmail() throws Exception {
        String email = email();
        TestClient owner = client();
        register(owner, email, "eski-sifre-123");
        EmailTestSupport.verify(owner, jdbc, email, "eski-sifre-123");

        for (int i = 0; i < 5; i++) {
            MvcResult result = client().postRequest("/api/auth/password-reset/request", Map.of("email", email));
            assertThat(result.getResponse().getStatus()).isEqualTo(200);
            jdbc.update("update email_request_events set created_at = created_at - interval '61 seconds' where bucket = 'password-reset'");
        }
        assertThat(EmailTestSupport.links(owner, email, "PASSWORD_RESET")).hasSize(3);
    }

    @Test
    void sensitiveEmailRequestsAreLimitedPerIp() throws Exception {
        TestClient visitor = client();
        int lastStatus = 200;
        for (int i = 0; i < 11; i++) {
            lastStatus = visitor.postRequest("/api/auth/password-reset/request", Map.of("email", email()))
                    .getResponse().getStatus();
        }
        assertThat(lastStatus).isEqualTo(429);
    }

    @Test
    void concurrentQuotaReservationNeverExceedsDailyLimitAndKeepsResetReserve() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(12);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> futures = new ArrayList<>();
        for (int i = 0; i < 320; i++) {
            String purpose = i % 4 == 0 ? EmailQuotaService.PASSWORD_RESET : EmailQuotaService.VERIFICATION;
            futures.add(pool.submit(() -> {
                start.await();
                return quota.reserveAttempt(purpose);
            }));
        }
        start.countDown();
        int accepted = 0;
        for (Future<Boolean> future : futures) {
            if (future.get()) accepted++;
        }
        pool.shutdown();

        LocalDate day = LocalDate.now(ZoneOffset.UTC);
        int total = jdbc.queryForObject("select total_attempts from email_quota_days where day = ?", Integer.class, day);
        int verification = jdbc.queryForObject("select verification_attempts from email_quota_days where day = ?", Integer.class, day);
        assertThat(total).isEqualTo(accepted).isLessThanOrEqualTo(290);
        assertThat(verification).isLessThanOrEqualTo(260);
        assertThat(quota.reserveAttempt(EmailQuotaService.VERIFICATION)).isEqualTo(verification < 260 && total < 290);
    }

    @Test
    void exhaustedQuotaStopsVerificationEmailAndAllowsLaterRecovery() throws Exception {
        LocalDate day = LocalDate.now(ZoneOffset.UTC);
        jdbc.update("""
                insert into email_quota_days (day, total_attempts, verification_attempts, reset_attempts)
                values (?, 260, 260, 0)
                """, day);
        String email = email();
        TestClient user = client();
        MvcResult registration = register(user, email, "gecerli-sifre");
        assertThat(registration.getResponse().getStatus()).isEqualTo(201);
        assertThat(EmailTestSupport.links(user, email, "EMAIL_VERIFICATION")).isEmpty();

        assertThat(quota.reserveAttempt(EmailQuotaService.PASSWORD_RESET)).isTrue();

        jdbc.update("delete from email_quota_days");
        jdbc.update("update email_request_events set created_at = created_at - interval '2 minutes'");
        user.postRequest("/api/auth/email-verification/resend", Map.of("email", email));
        String token = EmailTestSupport.latestToken(user, email, "EMAIL_VERIFICATION");
        assertThat(confirm(user, token, "gecerli-sifre").getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void existingAccountsRemainVerifiedAndCanLogIn() throws Exception {
        String email = email();
        TestClient legacy = client();
        JsonNode session = legacy.login(email, "Eski Kullanıcı");
        assertThat(session.get("authenticated").asBoolean()).isTrue();
        assertThat(jdbc.queryForObject("""
                select count(*) from users where lower(email) = ? and email_verified_at is not null
                """, Integer.class, email)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                select count(*) from flyway_schema_history where version = '6' and success
                """, Integer.class)).isEqualTo(1);
    }

    @Test
    void registrationAcceptsSingleCharacterUsernameWithoutPassword() throws Exception {
        TestClient user = client();
        String email = email();
        String single = null;
        for (char letter = 'b'; letter <= 'y'; letter++) {
            String candidate = String.valueOf(letter);
            Integer used = jdbc.queryForObject("select count(*) from profiles where username_normalized = ?", Integer.class, candidate);
            if (used != null && used == 0 && !candidate.equals("q") && !candidate.equals("x")) {
                single = candidate;
                break;
            }
        }
        assertThat(single).isNotNull();
        MvcResult registration = registerWithUsername(user, email, single);
        assertThat(registration.getResponse().getStatus()).as(registration.getResponse().getContentAsString()).isEqualTo(201);
        assertThat(jdbc.queryForObject("select username from pending_registrations where lower(email) = ?", String.class, email))
                .isEqualTo(single);

        String token = EmailTestSupport.latestToken(user, email, "EMAIL_VERIFICATION");
        JsonNode tokenStatus = user.json(user.postRequest("/api/auth/email-verification/status", Map.of("token", token)));
        assertThat(tokenStatus.get("status").asText()).isEqualTo("VALID");
        assertThat(tokenStatus.get("username").asText()).isEqualTo(single);
        assertThat(status(user, "/api/auth/email-verification/status", token)).isEqualTo("VALID");

        MvcResult confirmed = confirm(user, token, "tek-harf-sifre");
        assertThat(confirmed.getResponse().getStatus()).as(confirmed.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(user.json(confirmed).get("profile").get("username").asText()).isEqualTo(single);
        jdbc.update("delete from profiles where username_normalized = ?", single);
    }

    @Test
    void verificationLogsInAutomaticallyRotatesSessionAndKeepsCsrfUsable() throws Exception {
        TestClient user = client();
        String email = email();
        String chosen = username();
        assertThat(registerWithUsername(user, email, chosen).getResponse().getStatus()).isEqualTo(201);
        user.initializeAnonymousSession();
        user.getRequest("/api/auth/csrf");
        String sessionBefore = user.sessionId();

        String token = EmailTestSupport.latestToken(user, email, "EMAIL_VERIFICATION");
        MvcResult confirmed = confirm(user, token, "otomatik-giris-1");
        assertThat(confirmed.getResponse().getStatus()).as(confirmed.getResponse().getContentAsString()).isEqualTo(200);
        JsonNode body = user.json(confirmed);
        assertThat(body.get("authenticated").asBoolean()).isTrue();
        assertThat(body.get("onboarded").asBoolean()).isTrue();
        assertThat(body.get("loginRequired").asBoolean()).isFalse();
        assertThat(body.get("profile").get("username").asText()).isEqualTo(chosen);

        String sessionAfter = user.sessionId();
        assertThat(sessionAfter).isNotBlank().isNotEqualTo(sessionBefore);
        assertThat(user.json(user.getRequest("/api/auth/me")).get("authenticated").asBoolean()).isTrue();

        JsonNode next = user.json(user.getRequest("/api/auth/me"));
        assertThat(next.get("authenticated").asBoolean()).isTrue();
        assertThat(next.get("user").get("email").asText()).isEqualTo(email);

        MvcResult settings = user.putRequest("/api/owner/profile", Map.of("displayName", "Görünen Ad"));
        assertThat(settings.getResponse().getStatus()).as(settings.getResponse().getContentAsString()).isEqualTo(200);

        assertThat(jdbc.queryForObject("""
                select count(*) from users where lower(email) = ? and email_verified_at is not null and session_version = 0
                """, Integer.class, email)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                select count(*) from pending_registrations where lower(email) = ? and completed_at is null
                """, Integer.class, email)).isZero();
    }

    @Test
    void verificationFromAnotherDeviceAuthenticatesThatDevice() throws Exception {
        String email = email();
        TestClient registrationDevice = client();
        register(registrationDevice, email, "unused");
        String token = EmailTestSupport.latestToken(registrationDevice, email, "EMAIL_VERIFICATION");

        TestClient otherDevice = client();
        assertThat(status(otherDevice, "/api/auth/email-verification/status", token)).isEqualTo("VALID");
        MvcResult confirmed = confirm(otherDevice, token, "baska-cihaz-sifre");
        assertThat(confirmed.getResponse().getStatus()).isEqualTo(200);
        assertThat(otherDevice.json(otherDevice.getRequest("/api/auth/me")).get("authenticated").asBoolean()).isTrue();
        assertThat(registrationDevice.json(registrationDevice.getRequest("/api/auth/me")).get("authenticated").asBoolean()).isFalse();
    }

    @Test
    void laterRegistrationDoesNotChangeUsernameBoundToEarlierToken() throws Exception {
        String email = email();
        TestClient first = client();
        assertThat(registerWithUsername(first, email, "ilksecim").getResponse().getStatus()).isEqualTo(201);
        String firstToken = EmailTestSupport.latestToken(first, email, "EMAIL_VERIFICATION");

        TestClient second = client();
        assertThat(registerWithUsername(second, email, "ikincisecim").getResponse().getStatus()).isEqualTo(201);

        JsonNode firstStatus = first.json(first.postRequest("/api/auth/email-verification/status", Map.of("token", firstToken)));
        assertThat(firstStatus.get("status").asText()).isEqualTo("VALID");
        assertThat(firstStatus.get("username").asText()).isEqualTo("ilksecim");

        MvcResult confirmed = confirm(first, firstToken, "ilk-baglanti-sifre");
        assertThat(confirmed.getResponse().getStatus()).as(confirmed.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(first.json(confirmed).get("profile").get("username").asText()).isEqualTo("ilksecim");
        assertThat(jdbc.queryForObject("select count(*) from users where lower(email) = ?", Integer.class, email)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                select count(*) from pending_registrations where lower(email) = ? and completed_at is null
                """, Integer.class, email)).isZero();
    }

    @Test
    void usernameTakenDuringVerificationCanBeChangedWithoutLosingToken() throws Exception {
        String email = email();
        String contested = username();
        TestClient pendingUser = client();
        assertThat(registerWithUsername(pendingUser, email, contested).getResponse().getStatus()).isEqualTo(201);
        String token = EmailTestSupport.latestToken(pendingUser, email, "EMAIL_VERIFICATION");

        TestClient other = client();
        other.login(email(), "Diğer Kullanıcı");
        other.createProfile(contested, "Diğer Kullanıcı");

        MvcResult conflict = pendingUser.postRequest("/api/auth/email-verification/confirm", Map.of(
                "token", token, "username", contested, "password", "kullanici-adi-sifre", "passwordConfirmation", "kullanici-adi-sifre"));
        assertThat(conflict.getResponse().getStatus()).isEqualTo(409);
        assertThat(pendingUser.json(conflict).get("code").asText()).isEqualTo("USERNAME_TAKEN");
        assertThat(status(pendingUser, "/api/auth/email-verification/status", token)).isEqualTo("VALID");
        assertThat(jdbc.queryForObject("select count(*) from users where lower(email) = ?", Integer.class, email)).isZero();

        String replacement = username();
        MvcResult confirmed = pendingUser.postRequest("/api/auth/email-verification/confirm", Map.of(
                "token", token, "username", replacement, "password", "kullanici-adi-sifre", "passwordConfirmation", "kullanici-adi-sifre"));
        assertThat(confirmed.getResponse().getStatus()).as(confirmed.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(pendingUser.json(confirmed).get("profile").get("username").asText()).isEqualTo(replacement);
        assertThat(pendingUser.json(confirmed).get("authenticated").asBoolean()).isTrue();
    }

    @Test
    void invalidPasswordAndUsernameKeepVerificationTokenUsable() throws Exception {
        String email = email();
        TestClient user = client();
        register(user, email, "unused");
        String token = EmailTestSupport.latestToken(user, email, "EMAIL_VERIFICATION");

        MvcResult weak = confirm(user, token, "kisa");
        assertThat(weak.getResponse().getStatus()).isEqualTo(400);
        MvcResult mismatch = user.postRequest("/api/auth/email-verification/confirm", Map.of(
                "token", token, "password", "gecerli-sifre-1", "passwordConfirmation", "farkli-sifre-1"));
        assertThat(mismatch.getResponse().getStatus()).isEqualTo(400);
        MvcResult invalidUsername = user.postRequest("/api/auth/email-verification/confirm", Map.of(
                "token", token, "username", "gecersiz-ad", "password", "gecerli-sifre-1", "passwordConfirmation", "gecerli-sifre-1"));
        assertThat(invalidUsername.getResponse().getStatus()).isEqualTo(400);
        assertThat(status(user, "/api/auth/email-verification/status", token)).isEqualTo("VALID");
        assertThat(user.json(user.getRequest("/api/auth/me")).get("authenticated").asBoolean()).isFalse();

        MvcResult confirmed = confirm(user, token, "gecerli-sifre-1");
        assertThat(confirmed.getResponse().getStatus()).isEqualTo(200);
        assertThat(user.json(confirmed).get("authenticated").asBoolean()).isTrue();

        MvcResult replay = confirm(client(), token, "gecerli-sifre-1");
        assertThat(replay.getResponse().getStatus()).isEqualTo(400);
        assertThat(jdbc.queryForObject("select count(*) from users where lower(email) = ?", Integer.class, email)).isEqualTo(1);
    }

    @Test
    void legacyPendingRegistrationWithoutUsernameCanBeCompleted() throws Exception {
        String email = email();
        TestClient user = client();
        register(user, email, "unused");
        String token = EmailTestSupport.latestToken(user, email, "EMAIL_VERIFICATION");
        jdbc.update("update pending_registrations set username = null, name = 'Eski Kişi' where lower(email) = ?", email);

        JsonNode tokenStatus = user.json(user.postRequest("/api/auth/email-verification/status", Map.of("token", token)));
        assertThat(tokenStatus.get("status").asText()).isEqualTo("VALID");
        assertThat(tokenStatus.get("username").isNull()).isTrue();

        MvcResult missing = confirm(user, token, "eski-kayit-sifre");
        assertThat(missing.getResponse().getStatus()).isEqualTo(400);
        assertThat(status(user, "/api/auth/email-verification/status", token)).isEqualTo("VALID");

        String chosen = username();
        MvcResult confirmed = user.postRequest("/api/auth/email-verification/confirm", Map.of(
                "token", token, "username", chosen, "password", "eski-kayit-sifre", "passwordConfirmation", "eski-kayit-sifre"));
        assertThat(confirmed.getResponse().getStatus()).as(confirmed.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(user.json(confirmed).get("authenticated").asBoolean()).isTrue();
        assertThat(user.json(confirmed).get("profile").get("username").asText()).isEqualTo(chosen);
        assertThat(user.json(confirmed).get("profile").get("displayName").asText()).isEqualTo("Eski Kişi");
    }

    @Test
    void duplicatePendingEmailRegistrationsCreateOnlyOneAccount() throws Exception {
        String email = email();
        TestClient first = client();
        TestClient second = client();
        register(first, email, "unused");
        String firstToken = EmailTestSupport.latestToken(first, email, "EMAIL_VERIFICATION");
        register(second, email, "unused");
        String secondToken = EmailTestSupport.latestToken(second, email, "EMAIL_VERIFICATION");

        assertThat(confirm(first, firstToken, "ilk-hesap-sifre").getResponse().getStatus()).isEqualTo(200);
        MvcResult other = confirm(second, secondToken, "ikinci-hesap-sifre");
        assertThat(other.getResponse().getStatus()).isEqualTo(400);
        assertThat(jdbc.queryForObject("select count(*) from users where lower(email) = ?", Integer.class, email)).isEqualTo(1);
        assertThat(second.json(second.getRequest("/api/auth/me")).get("authenticated").asBoolean()).isFalse();
    }

    @Test
    void migrationAddsPendingUsernameAndRemovesPendingPassword() {
        assertThat(jdbc.queryForObject("""
                select count(*) from flyway_schema_history where version = '7' and success
                """, Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                select count(*) from information_schema.columns
                where table_name = 'pending_registrations' and column_name = 'username'
                """, Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                select count(*) from information_schema.columns
                where table_name = 'pending_registrations' and column_name = 'password_hash'
                """, Integer.class)).isZero();
        assertThat(jdbc.queryForObject("""
                select count(*) from flyway_schema_history where version = '6' and success
                """, Integer.class)).isEqualTo(1);
    }

    @Test
    void disabledMailDoesNotContactProviderAndCaptureIsAvailableLocally() throws Exception {
        TestClient user = client();
        String email = email();
        register(user, email, "gecerli-sifre");
        JsonNode config = user.json(user.getRequest("/api/config"));
        assertThat(config.get("localMailCaptureEnabled").asBoolean()).isTrue();
        assertThat(config.has("apiKey")).isFalse();
        assertThat(EmailTestSupport.links(user, email, "EMAIL_VERIFICATION")).hasSize(1);
        assertThat(jdbc.queryForObject("select count(*) from email_quota_days", Integer.class)).isZero();
    }
}
