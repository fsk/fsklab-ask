package codes.fsk.ask;

import static org.assertj.core.api.Assertions.assertThat;

import codes.fsk.ask.mail.BrevoEmailSender;
import codes.fsk.ask.mail.EmailDeliveryResult;
import codes.fsk.ask.mail.EmailDeliveryWorker;
import codes.fsk.ask.mail.EmailMessage;
import codes.fsk.ask.mail.EmailQuotaService;
import codes.fsk.ask.support.PostgresIntegrationTest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

class BrevoEmailDeliveryTest extends PostgresIntegrationTest {

    private static final HttpServer SERVER;
    private static final AtomicInteger STATUS = new AtomicInteger(201);
    private static final AtomicReference<String> BODY = new AtomicReference<>("{\"messageId\":\"test\"}");
    private static final AtomicInteger DELAY_MS = new AtomicInteger();
    private static final AtomicInteger REQUESTS = new AtomicInteger();
    private static final List<String> API_KEYS = new CopyOnWriteArrayList<>();
    private static final List<String> BODIES = new CopyOnWriteArrayList<>();

    static {
        try {
            SERVER = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
        SERVER.createContext("/v3/smtp/email", exchange -> {
            REQUESTS.incrementAndGet();
            API_KEYS.add(String.valueOf(exchange.getRequestHeaders().getFirst("api-key")));
            BODIES.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            int delay = DELAY_MS.get();
            if (delay > 0) {
                try {
                    Thread.sleep(delay);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
            byte[] response = BODY.get().getBytes(StandardCharsets.UTF_8);
            try {
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(STATUS.get(), response.length);
                exchange.getResponseBody().write(response);
            } catch (IOException ignored) {
                // İstemci zaman aşımında bağlantıyı kapatabilir.
            } finally {
                exchange.close();
            }
        });
        SERVER.start();
    }

    @DynamicPropertySource
    static void mailProperties(DynamicPropertyRegistry registry) {
        registry.add("app.mail.enabled", () -> "true");
        registry.add("app.mail.api-key", () -> "test-brevo-key");
        registry.add("app.mail.api-url", () -> "http://127.0.0.1:" + SERVER.getAddress().getPort() + "/v3/smtp/email");
        registry.add("app.mail.read-timeout", () -> "500ms");
        registry.add("app.mail.connect-timeout", () -> "500ms");
        registry.add("app.mail.worker-enabled", () -> "false");
    }

    @AfterAll
    static void stopServer() {
        SERVER.stop(0);
    }

    @Autowired BrevoEmailSender sender;
    @Autowired EmailDeliveryWorker worker;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;

    @BeforeEach
    void reset() {
        STATUS.set(201);
        BODY.set("{\"messageId\":\"test\"}");
        DELAY_MS.set(0);
        REQUESTS.set(0);
        API_KEYS.clear();
        BODIES.clear();
        jdbc.update("delete from email_outbox");
        jdbc.update("delete from email_quota_days");
    }

    private EmailMessage message() {
        return new EmailMessage("kisi@example.com", "E-posta adresini doğrula | ask", "<p>Merhaba</p>", "Merhaba");
    }

    private UUID enqueue(String purpose) {
        UUID id = UUID.randomUUID();
        Instant now = Instant.now();
        jdbc.update("""
                insert into email_outbox (id, purpose, recipient, subject, html_content, text_content,
                    delivery_key, status, attempts, next_attempt_at, created_at, updated_at)
                values (?, ?, ?, ?, ?, ?, ?, 'PENDING', 0, ?, ?, ?)
                """, id, purpose,
                cipher("kisi@example.com"), cipher("Konu"), cipher("<p>İçerik</p>"), cipher("İçerik"),
                "test:" + id, Timestamp.from(now), Timestamp.from(now), Timestamp.from(now));
        return id;
    }

    @Autowired codes.fsk.ask.mail.OutboxCipher outboxCipher;

    private String cipher(String value) {
        return outboxCipher.encrypt(value);
    }

    private String status(UUID id) {
        return jdbc.queryForObject("select status from email_outbox where id = ?", String.class, id);
    }

    @Test
    void sendsHtmlAndTextThroughBrevoApi() throws Exception {
        EmailDeliveryResult result = sender.send(message());
        assertThat(result.outcome()).isEqualTo(EmailDeliveryResult.Outcome.SENT);
        assertThat(API_KEYS).containsExactly("test-brevo-key");
        JsonNode body = mapper.readTree(BODIES.getFirst());
        assertThat(body.get("sender").get("email").asText()).isEqualTo("noreply@fsk.codes");
        assertThat(body.get("sender").get("name").asText()).isEqualTo("ask");
        assertThat(body.get("to").get(0).get("email").asText()).isEqualTo("kisi@example.com");
        assertThat(body.has("htmlContent")).isTrue();
        assertThat(body.has("textContent")).isTrue();
    }

    @Test
    void handlesRateLimitServerErrorAndQuotaExhaustion() {
        STATUS.set(429);
        BODY.set("{\"code\":\"too_many_requests\",\"message\":\"Too many requests\"}");
        assertThat(sender.send(message()).outcome()).isEqualTo(EmailDeliveryResult.Outcome.RATE_LIMITED);

        STATUS.set(500);
        BODY.set("{\"code\":\"internal_error\"}");
        assertThat(sender.send(message()).outcome()).isEqualTo(EmailDeliveryResult.Outcome.SERVER_ERROR);

        STATUS.set(402);
        BODY.set("{\"code\":\"not_enough_credits\",\"message\":\"Not enough credits\"}");
        assertThat(sender.send(message()).outcome()).isEqualTo(EmailDeliveryResult.Outcome.QUOTA_EXHAUSTED);
    }

    @Test
    void handlesTimeoutWithoutAutomaticDuplicateDelivery() {
        DELAY_MS.set(2000);
        UUID id = enqueue(EmailQuotaService.VERIFICATION);
        worker.processBatch();
        assertThat(status(id)).isEqualTo("UNKNOWN");
        assertThat(REQUESTS.get()).isEqualTo(1);
        worker.processBatch();
        assertThat(REQUESTS.get()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select text_content from email_outbox where id = ?", String.class, id)).isNull();
    }

    @Test
    void retriesRateLimitWithinBoundAndDoesNotRetryServerErrors() {
        STATUS.set(429);
        UUID limited = enqueue(EmailQuotaService.PASSWORD_RESET);
        worker.processBatch();
        assertThat(REQUESTS.get()).isEqualTo(3);
        assertThat(status(limited)).isEqualTo("FAILED");
        int attempts = jdbc.queryForObject(
                "select total_attempts from email_quota_days where day = (now() at time zone 'utc')::date",
                Integer.class);
        assertThat(attempts).isEqualTo(3);

        REQUESTS.set(0);
        STATUS.set(500);
        UUID failed = enqueue(EmailQuotaService.VERIFICATION);
        worker.processBatch();
        assertThat(REQUESTS.get()).isEqualTo(1);
        assertThat(status(failed)).isEqualTo("UNKNOWN");
    }

    @Test
    void successfulDeliveryIsRecordedOnceAndContentIsRemoved() {
        UUID id = enqueue(EmailQuotaService.VERIFICATION);
        worker.processBatch();
        worker.processBatch();
        assertThat(status(id)).isEqualTo("SENT");
        assertThat(REQUESTS.get()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select html_content from email_outbox where id = ?", String.class, id)).isNull();
    }

    @Test
    void quotaExhaustionPreventsProviderRequest() {
        jdbc.update("""
                insert into email_quota_days (day, total_attempts, verification_attempts, reset_attempts)
                values ((now() at time zone 'utc')::date, 290, 260, 30)
                """);
        UUID id = enqueue(EmailQuotaService.PASSWORD_RESET);
        worker.processBatch();
        assertThat(REQUESTS.get()).isZero();
        assertThat(status(id)).isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("select last_error from email_outbox where id = ?", String.class, id))
                .isEqualTo("DAILY_QUOTA_EXHAUSTED");
    }
}
