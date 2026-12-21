package codes.fsk.ask;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import codes.fsk.ask.common.CryptoUtils;
import codes.fsk.ask.support.PostgresIntegrationTest;
import codes.fsk.ask.support.SqlStatementCounter;
import codes.fsk.ask.support.TestClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.sql.DataSource;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@TestPropertySource(properties = {
        "spring.jpa.properties.hibernate.session_factory.statement_inspector=codes.fsk.ask.support.SqlStatementCounter",
        "app.rate-limit.enabled=false",
        "app.admin-emails=phase25-admin@example.com"
})
class Phase25IntegrationTest extends PostgresIntegrationTest {

    private static final AtomicInteger SEQ = new AtomicInteger();
    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;

    private TestClient client() {
        return new TestClient(mvc, mapper);
    }

    private String unique(String prefix) {
        return prefix + SEQ.incrementAndGet() + "_" + (System.nanoTime() % 100000);
    }

    private TestClient owner(String username) throws Exception {
        TestClient owner = client();
        owner.login(username + "@example.com", username);
        MvcResult result = owner.postRequest("/api/auth/onboarding", Map.of(
                "username", username, "displayName", "Kullanıcı " + username, "questionPrompt", "Sor bakalım"));
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return owner;
    }

    private TestClient copyAnonymous(TestClient source) {
        TestClient copy = client();
        Cookie cookie = source.cookie("ask_anon");
        if (cookie != null) {
            copy.setCookie(new Cookie(cookie.getName(), cookie.getValue()));
        }
        return copy;
    }

    private MvcResult postWithKey(TestClient client, String path, Object body, String key) throws Exception {
        var builder = post(path);
        if (key != null) {
            builder.header("Idempotency-Key", key);
        }
        return client.perform(builder, body);
    }

    private String submit(TestClient anonymous, String username, String content, String key) throws Exception {
        MvcResult result = postWithKey(anonymous, "/api/public/profiles/" + username + "/conversations",
                Map.of("content", content, "acknowledgedPublic", true), key);
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(201);
        return anonymous.json(result).get("conversationId").asText();
    }

    private int count(String sql, Object... args) {
        Integer value = jdbc.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    private String code(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString()).get("code").asText();
    }

    private void awaitLockWaiters(int expected) throws Exception {
        Instant deadline = Instant.now().plus(TIMEOUT);
        while (Instant.now().isBefore(deadline)) {
            int waiting = count("""
                    select count(*) from pg_stat_activity
                    where datname = current_database()
                      and wait_event_type = 'Lock'
                      and pid <> pg_backend_pid()
                    """);
            if (waiting >= expected) {
                return;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("Beklenen sayıda istek veritabanı kilidini beklemedi.");
    }

    private Connection holdSenderLock(UUID profileId, UUID sessionId) throws Exception {
        Connection connection = dataSource.getConnection();
        connection.setAutoCommit(false);
        try (PreparedStatement statement = connection.prepareStatement(
                "select pg_advisory_xact_lock(hashtextextended(cast(? as text), 0))")) {
            statement.setString(1, "sender:" + profileId + ":" + sessionId);
            statement.executeQuery().close();
        }
        return connection;
    }

    @Test
    void missingAndMalformedIdempotencyKeysAreRejectedForMessageSubmissions() throws Exception {
        String username = unique("p25key");
        TestClient owner = owner(username);
        TestClient anonymous = client();
        anonymous.initializeAnonymousSession();
        anonymous.automaticSubmissionContract = false;
        owner.automaticSubmissionContract = false;

        String submissionPath = "/api/public/profiles/" + username + "/conversations";
        Map<String, Object> submission = Map.of("content", "Anahtarsız gönderim", "acknowledgedPublic", true);
        for (String key : new String[] {null, "", "not-a-uuid"}) {
            MvcResult result = postWithKey(anonymous, submissionPath, submission, key);
            assertThat(result.getResponse().getStatus()).isEqualTo(400);
            assertThat(code(result)).isEqualTo("INVALID_IDEMPOTENCY_KEY");
        }

        anonymous.automaticSubmissionContract = true;
        String id = submit(anonymous, username, "Yanıt için konuşma", UUID.randomUUID().toString());
        owner.automaticSubmissionContract = true;
        assertThat(owner.postRequest("/api/conversations/" + id + "/replies", Map.of("content", "Sahip cevabı")).getResponse().getStatus()).isEqualTo(200);
        owner.automaticSubmissionContract = false;
        anonymous.automaticSubmissionContract = false;

        for (String key : new String[] {null, "not-a-uuid"}) {
            MvcResult anonymousReply = postWithKey(anonymous, "/api/conversations/" + id + "/replies",
                    Map.of("content", "Anahtarsız anonim yanıt"), key);
            assertThat(anonymousReply.getResponse().getStatus()).isEqualTo(400);
            assertThat(code(anonymousReply)).isEqualTo("INVALID_IDEMPOTENCY_KEY");

            MvcResult ownerReply = postWithKey(owner, "/api/conversations/" + id + "/replies",
                    Map.of("content", "Anahtarsız sahip yanıtı"), key);
            assertThat(ownerReply.getResponse().getStatus()).isEqualTo(400);
            assertThat(code(ownerReply)).isEqualTo("INVALID_IDEMPOTENCY_KEY");
        }

        UUID profileId = jdbc.queryForObject("select id from profiles where username = ?", UUID.class, username);
        assertThat(count("select count(*) from conversations where profile_id = ?", profileId)).isEqualTo(1);
        assertThat(count("select count(*) from messages where conversation_id = ?", UUID.fromString(id))).isEqualTo(2);

        MvcResult unrelated = anonymous.postRequest("/api/conversations/" + id + "/end", Map.of());
        assertThat(unrelated.getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void anonymousSessionInitializationSetsHttpOnlyCookieAndIsRequiredBeforeSubmission() throws Exception {
        String username = unique("p25session");
        owner(username);
        TestClient anonymous = client();
        anonymous.automaticSubmissionContract = false;

        MvcResult before = postWithKey(anonymous, "/api/public/profiles/" + username + "/conversations",
                Map.of("content", "Oturumdan önce", "acknowledgedPublic", true), UUID.randomUUID().toString());
        assertThat(before.getResponse().getStatus()).isEqualTo(403);
        assertThat(code(before)).isEqualTo("ANONYMOUS_SESSION_REQUIRED");

        MvcResult initialized = anonymous.perform(post("/api/anonymous/session"), Map.of());
        assertThat(initialized.getResponse().getStatus()).isEqualTo(204);
        String cookieHeader = initialized.getResponse().getHeaders(HttpHeaders.SET_COOKIE).stream()
                .filter(value -> value.startsWith("ask_anon="))
                .findFirst()
                .orElseThrow();
        assertThat(cookieHeader).contains("HttpOnly");
        assertThat(cookieHeader).contains("SameSite=Lax");
        assertThat(cookieHeader).contains("Path=/");
        Cookie first = anonymous.cookie("ask_anon");
        assertThat(first).isNotNull();

        anonymous.initializeAnonymousSession();
        assertThat(anonymous.cookie("ask_anon").getValue()).isEqualTo(first.getValue());

        String key = UUID.randomUUID().toString();
        String id = submit(anonymous, username, "Oturumdan sonra", key);
        assertThat(jdbc.queryForObject("select anonymous_session_id from conversations where id = ?", UUID.class, UUID.fromString(id)))
                .isEqualTo(jdbc.queryForObject("select id from anonymous_sessions where token_hash = ?", UUID.class,
                        CryptoUtils.sha256(first.getValue())));
        assertThat(count("select count(*) from idempotency_records where idempotency_key = ? and session_token_cipher is not null",
                UUID.fromString(key))).isZero();
    }

    @Test
    void missingInvalidAndStaleModerationRevisionsAreRejected() throws Exception {
        String username = unique("p25rev");
        TestClient owner = owner(username);
        TestClient anonymous = client();
        String id = submit(anonymous, username, "Revizyon", UUID.randomUUID().toString());
        owner.postRequest("/api/conversations/" + id + "/replies", Map.of("content", "Cevap"));
        JsonNode followUp = anonymous.json(anonymous.postRequest("/api/conversations/" + id + "/replies", Map.of("content", "Takip")));
        String messageId = followUp.get("messages").get(2).get("id").asText();

        for (String action : List.of("approve", "reject")) {
            MvcResult missingBody = owner.perform(post("/api/owner/messages/" + messageId + "/" + action), null);
            assertThat(missingBody.getResponse().getStatus()).isEqualTo(400);
            assertThat(code(missingBody)).isEqualTo("MODERATION_REVISION_REQUIRED");

            MvcResult missingField = owner.postRequest("/api/owner/messages/" + messageId + "/" + action, Map.of());
            assertThat(missingField.getResponse().getStatus()).isEqualTo(400);
            assertThat(code(missingField)).isEqualTo("MODERATION_REVISION_REQUIRED");

            MvcResult negative = owner.postRequest("/api/owner/messages/" + messageId + "/" + action,
                    Map.of("expectedModerationRevision", -1));
            assertThat(negative.getResponse().getStatus()).isEqualTo(400);
            assertThat(code(negative)).isEqualTo("INVALID_MODERATION_REVISION");

            MvcResult text = owner.postRequest("/api/owner/messages/" + messageId + "/" + action,
                    Map.of("expectedModerationRevision", "sıfır"));
            assertThat(text.getResponse().getStatus()).isEqualTo(400);
        }
        assertThat(jdbc.queryForObject("select moderation_status from messages where id = ?", String.class, UUID.fromString(messageId)))
                .isEqualTo("PENDING");

        assertThat(owner.postRequest("/api/owner/messages/" + messageId + "/reject",
                Map.of("expectedModerationRevision", 0)).getResponse().getStatus()).isEqualTo(200);
        MvcResult stale = owner.postRequest("/api/owner/messages/" + messageId + "/approve",
                Map.of("expectedModerationRevision", 0));
        assertThat(stale.getResponse().getStatus()).isEqualTo(409);
        assertThat(code(stale)).isEqualTo("MODERATION_STATE_CHANGED");
        assertThat(owner.postRequest("/api/owner/messages/" + messageId + "/approve",
                Map.of("expectedModerationRevision", 1)).getResponse().getStatus()).isEqualTo(200);
        assertThat(jdbc.queryForObject("select moderation_status from messages where id = ?", String.class, UUID.fromString(messageId)))
                .isEqualTo("APPROVED");
    }

    @Test
    void replayRespectsDeletedHiddenClosedAndBlockedState() throws Exception {
        String username = unique("p25replay");
        TestClient owner = owner(username);

        TestClient deletedSender = client();
        String deletedKey = UUID.randomUUID().toString();
        String deletedId = submit(deletedSender, username, "Silinecek", deletedKey);
        assertThat(owner.deleteRequest("/api/owner/conversations/" + deletedId).getResponse().getStatus()).isEqualTo(204);
        MvcResult deletedReplay = postWithKey(deletedSender, "/api/public/profiles/" + username + "/conversations",
                Map.of("content", "Silinecek", "acknowledgedPublic", true), deletedKey);
        assertThat(deletedReplay.getResponse().getStatus()).isEqualTo(404);

        TestClient hiddenSender = client();
        String hiddenId = submit(hiddenSender, username, "Gizlenecek", UUID.randomUUID().toString());
        owner.postRequest("/api/conversations/" + hiddenId + "/replies", Map.of("content", "Cevap"));
        String hiddenReplyKey = UUID.randomUUID().toString();
        assertThat(postWithKey(hiddenSender, "/api/conversations/" + hiddenId + "/replies",
                Map.of("content", "Gizlenecek yanıt"), hiddenReplyKey).getResponse().getStatus()).isEqualTo(200);
        assertThat(owner.postRequest("/api/owner/conversations/" + hiddenId + "/hide", Map.of()).getResponse().getStatus()).isEqualTo(200);
        MvcResult hiddenReplay = postWithKey(hiddenSender, "/api/conversations/" + hiddenId + "/replies",
                Map.of("content", "Gizlenecek yanıt"), hiddenReplyKey);
        assertThat(hiddenReplay.getResponse().getStatus()).isEqualTo(409);
        assertThat(code(hiddenReplay)).isEqualTo("CONVERSATION_HIDDEN");

        TestClient closedSender = client();
        String closedId = submit(closedSender, username, "Kapanacak", UUID.randomUUID().toString());
        owner.postRequest("/api/conversations/" + closedId + "/replies", Map.of("content", "Cevap"));
        String closedKey = UUID.randomUUID().toString();
        assertThat(postWithKey(closedSender, "/api/conversations/" + closedId + "/replies",
                Map.of("content", "Kapanmadan yanıt"), closedKey).getResponse().getStatus()).isEqualTo(200);
        assertThat(closedSender.postRequest("/api/conversations/" + closedId + "/end", Map.of()).getResponse().getStatus()).isEqualTo(200);
        int messagesBefore = count("select count(*) from messages where conversation_id = ?", UUID.fromString(closedId));
        int notificationsBefore = count("select count(*) from notifications where conversation_id = ?", UUID.fromString(closedId));
        MvcResult closedReplay = postWithKey(closedSender, "/api/conversations/" + closedId + "/replies",
                Map.of("content", "Kapanmadan yanıt"), closedKey);
        assertThat(closedReplay.getResponse().getStatus()).isEqualTo(200);
        assertThat(closedSender.json(closedReplay).get("closed").asBoolean()).isTrue();
        assertThat(count("select count(*) from messages where conversation_id = ?", UUID.fromString(closedId))).isEqualTo(messagesBefore);
        assertThat(count("select count(*) from notifications where conversation_id = ?", UUID.fromString(closedId))).isEqualTo(notificationsBefore);
        MvcResult newClosedReply = postWithKey(closedSender, "/api/conversations/" + closedId + "/replies",
                Map.of("content", "Kapanmadan sonra yeni"), UUID.randomUUID().toString());
        assertThat(newClosedReply.getResponse().getStatus()).isEqualTo(409);

        TestClient blockedSender = client();
        String blockedKey = UUID.randomUUID().toString();
        String blockedId = submit(blockedSender, username, "Engellenecek", blockedKey);
        owner.postRequest("/api/conversations/" + blockedId + "/replies", Map.of("content", "Cevap"));
        String blockedReplyKey = UUID.randomUUID().toString();
        assertThat(postWithKey(blockedSender, "/api/conversations/" + blockedId + "/replies",
                Map.of("content", "Engel öncesi yanıt"), blockedReplyKey).getResponse().getStatus()).isEqualTo(200);
        assertThat(owner.postRequest("/api/owner/conversations/" + blockedId + "/block-sender", Map.of()).getResponse().getStatus()).isEqualTo(200);
        MvcResult blockedSubmissionReplay = postWithKey(blockedSender, "/api/public/profiles/" + username + "/conversations",
                Map.of("content", "Engellenecek", "acknowledgedPublic", true), blockedKey);
        assertThat(blockedSubmissionReplay.getResponse().getStatus()).isEqualTo(403);
        assertThat(code(blockedSubmissionReplay)).isEqualTo("SENDER_BLOCKED");
        MvcResult blockedReplyReplay = postWithKey(blockedSender, "/api/conversations/" + blockedId + "/replies",
                Map.of("content", "Engel öncesi yanıt"), blockedReplyKey);
        assertThat(blockedReplyReplay.getResponse().getStatus()).isEqualTo(403);
        assertThat(code(blockedReplyReplay)).isEqualTo("SENDER_BLOCKED");
        assertThat(count("select count(*) from messages where conversation_id = ? and content = 'Engel öncesi yanıt'",
                UUID.fromString(blockedId))).isEqualTo(1);
    }

    @Test
    void replayRejectsExpiredRevokedAndDifferentAnonymousSessions() throws Exception {
        String username = unique("p25expired");
        owner(username);

        TestClient expired = client();
        String expiredKey = UUID.randomUUID().toString();
        submit(expired, username, "Süresi dolacak gönderim", expiredKey);
        Cookie expiredCookie = expired.cookie("ask_anon");
        jdbc.update("update anonymous_sessions set expires_at = ? where token_hash = ?",
                Timestamp.from(Instant.now().minusSeconds(60)), CryptoUtils.sha256(expiredCookie.getValue()));
        expired.automaticSubmissionContract = false;
        MvcResult expiredReplay = postWithKey(expired, "/api/public/profiles/" + username + "/conversations",
                Map.of("content", "Süresi dolacak gönderim", "acknowledgedPublic", true), expiredKey);
        assertThat(expiredReplay.getResponse().getStatus()).isEqualTo(403);
        assertThat(code(expiredReplay)).isEqualTo("ANONYMOUS_SESSION_REQUIRED");

        TestClient revoked = client();
        String revokedKey = UUID.randomUUID().toString();
        submit(revoked, username, "İptal edilecek gönderim", revokedKey);
        Cookie revokedCookie = revoked.cookie("ask_anon");
        jdbc.update("update anonymous_sessions set token_hash = ? where token_hash = ?",
                CryptoUtils.sha256("revoked-" + UUID.randomUUID()), CryptoUtils.sha256(revokedCookie.getValue()));
        revoked.automaticSubmissionContract = false;
        MvcResult revokedReplay = postWithKey(revoked, "/api/public/profiles/" + username + "/conversations",
                Map.of("content", "İptal edilecek gönderim", "acknowledgedPublic", true), revokedKey);
        assertThat(revokedReplay.getResponse().getStatus()).isEqualTo(403);

        TestClient original = client();
        String sharedKey = UUID.randomUUID().toString();
        String originalId = submit(original, username, "Oturuma bağlı gönderim", sharedKey);
        TestClient other = client();
        other.initializeAnonymousSession();
        MvcResult otherReplay = postWithKey(other, "/api/public/profiles/" + username + "/conversations",
                Map.of("content", "Oturuma bağlı gönderim", "acknowledgedPublic", true), sharedKey);
        assertThat(otherReplay.getResponse().getStatus()).isEqualTo(409);
        assertThat(code(otherReplay)).isEqualTo("IDEMPOTENCY_KEY_REUSED");
        assertThat(otherReplay.getResponse().getContentAsString()).doesNotContain(originalId);

        TestClient noCookie = client();
        noCookie.automaticSubmissionContract = false;
        MvcResult noCookieReplay = postWithKey(noCookie, "/api/public/profiles/" + username + "/conversations",
                Map.of("content", "Oturuma bağlı gönderim", "acknowledgedPublic", true), sharedKey);
        assertThat(noCookieReplay.getResponse().getStatus()).isEqualTo(403);
        assertThat(noCookie.cookie("ask_anon")).isNull();
        assertThat(noCookieReplay.getResponse().getHeaders(HttpHeaders.SET_COOKIE))
                .noneMatch(value -> value.startsWith("ask_anon="));
        assertThat(noCookieReplay.getResponse().getContentAsString()).doesNotContain(originalId);

        MvcResult legitimate = postWithKey(original, "/api/public/profiles/" + username + "/conversations",
                Map.of("content", "Oturuma bağlı gönderim", "acknowledgedPublic", true), sharedKey);
        assertThat(legitimate.getResponse().getStatus()).isEqualTo(201);
        assertThat(original.json(legitimate).get("conversationId").asText()).isEqualTo(originalId);
        UUID profileId = jdbc.queryForObject("select id from profiles where username = ?", UUID.class, username);
        assertThat(count("""
                select count(*) from messages m join conversations c on c.id = m.conversation_id
                where c.profile_id = ? and m.content = 'Oturuma bağlı gönderim'
                """, profileId)).isEqualTo(1);
    }

    @Test
    void ownerReplyReplayRequiresCurrentOwnershipAndExistingAccount() throws Exception {
        String username = unique("p25owner");
        TestClient owner = owner(username);
        TestClient anonymous = client();
        String id = submit(anonymous, username, "Sahip yanıtı", UUID.randomUUID().toString());
        String ownerKey = UUID.randomUUID().toString();
        assertThat(postWithKey(owner, "/api/conversations/" + id + "/replies",
                Map.of("content", "Sahibin yanıtı"), ownerKey).getResponse().getStatus()).isEqualTo(200);

        TestClient stranger = owner(unique("p25stranger"));
        MvcResult strangerReplay = postWithKey(stranger, "/api/conversations/" + id + "/replies",
                Map.of("content", "Sahibin yanıtı"), ownerKey);
        assertThat(strangerReplay.getResponse().getStatus()).isEqualTo(403);

        MvcResult ownerReplay = postWithKey(owner, "/api/conversations/" + id + "/replies",
                Map.of("content", "Sahibin yanıtı"), ownerKey);
        assertThat(ownerReplay.getResponse().getStatus()).isEqualTo(200);
        assertThat(count("select count(*) from messages where conversation_id = ? and content = 'Sahibin yanıtı'",
                UUID.fromString(id))).isEqualTo(1);

        UUID otherUser = jdbc.queryForObject("""
                select user_id from profiles
                where username like 'p25stranger%'
                order by created_at desc limit 1
                """, UUID.class);
        jdbc.update("delete from profiles where user_id = ?", otherUser);
        jdbc.update("update profiles set user_id = ? where username = ?", otherUser, username);
        assertThat(stranger.getRequest("/api/auth/me").getResponse().getStatus()).isEqualTo(200);
        MvcResult changedOwner = postWithKey(owner, "/api/conversations/" + id + "/replies",
                Map.of("content", "Sahibin yanıtı"), ownerKey);
        assertThat(changedOwner.getResponse().getStatus()).isEqualTo(403);

        String deletedUsername = unique("p25deleted");
        TestClient deletedOwner = owner(deletedUsername);
        TestClient sender = client();
        String deletedConversation = submit(sender, deletedUsername, "Hesap silinecek", UUID.randomUUID().toString());
        String deletedOwnerKey = UUID.randomUUID().toString();
        assertThat(postWithKey(deletedOwner, "/api/conversations/" + deletedConversation + "/replies",
                Map.of("content", "Silinen hesabın yanıtı"), deletedOwnerKey).getResponse().getStatus()).isEqualTo(200);
        assertThat(deletedOwner.perform(delete("/api/auth/account"),
                Map.of("confirmation", deletedUsername)).getResponse().getStatus()).isEqualTo(204);
        assertThat(count("select count(*) from profiles where username = ?", deletedUsername)).isZero();
        MvcResult deletedReplay = postWithKey(deletedOwner, "/api/conversations/" + deletedConversation + "/replies",
                Map.of("content", "Silinen hesabın yanıtı"), deletedOwnerKey);
        assertThat(deletedReplay.getResponse().getStatus()).isIn(401, 403, 404);
        assertThat(deletedReplay.getResponse().getContentAsString()).doesNotContain("Silinen hesabın yanıtı");
    }

    @RepeatedTest(2)
    void blockingConcurrentlyWithMultipleRepliesAcrossConversationsRejectsRepliesAfterCommit() throws Exception {
        String username = unique("p25multi");
        String otherUsername = unique("p25multiother");
        TestClient owner = owner(username);
        TestClient otherOwner = owner(otherUsername);
        TestClient sender = client();
        TestClient unrelated = client();

        List<String> conversations = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            String id = submit(sender, username, "Çoklu yanıt konuşması " + i, UUID.randomUUID().toString());
            owner.postRequest("/api/conversations/" + id + "/replies", Map.of("content", "Sahip cevabı " + i));
            conversations.add(id);
        }
        String unrelatedConversation = submit(unrelated, username, "İlgisiz çoklu", UUID.randomUUID().toString());
        owner.postRequest("/api/conversations/" + unrelatedConversation + "/replies", Map.of("content", "İlgisiz cevap"));
        String otherProfileConversation = submit(sender, otherUsername, "Başka profil çoklu", UUID.randomUUID().toString());
        otherOwner.postRequest("/api/conversations/" + otherProfileConversation + "/replies", Map.of("content", "Başka profil cevabı"));

        UUID profileId = jdbc.queryForObject("select id from profiles where username = ?", UUID.class, username);
        UUID sessionId = jdbc.queryForObject("select anonymous_session_id from conversations where id = ?",
                UUID.class, UUID.fromString(conversations.get(0)));
        int notificationsBefore = count("select count(*) from notifications where type = 'ANONYMOUS_REPLY'");

        ExecutorService pool = Executors.newFixedThreadPool(4);
        List<MvcResult> results = new ArrayList<>();
        try (Connection blocker = holdSenderLock(profileId, sessionId)) {
            try (PreparedStatement statement = blocker.prepareStatement("""
                    insert into blocked_senders (id, profile_id, anonymous_session_id, source_conversation_id, created_at)
                    values (?, ?, ?, ?, now())
                    """)) {
                statement.setObject(1, UUID.randomUUID());
                statement.setObject(2, profileId);
                statement.setObject(3, sessionId);
                statement.setObject(4, UUID.fromString(conversations.get(0)));
                statement.executeUpdate();
            }
            List<Future<MvcResult>> futures = new ArrayList<>();
            for (int i = 0; i < conversations.size(); i++) {
                String id = conversations.get(i);
                int index = i;
                TestClient replyClient = copyAnonymous(sender);
                futures.add(pool.submit(() -> postWithKey(replyClient, "/api/conversations/" + id + "/replies",
                        Map.of("content", "Engel sırasında yanıt " + index), UUID.randomUUID().toString())));
            }
            awaitLockWaiters(conversations.size());
            for (Future<MvcResult> future : futures) {
                assertThat(future.isDone()).isFalse();
            }
            blocker.commit();
            for (Future<MvcResult> future : futures) {
                results.add(future.get(TIMEOUT.toSeconds(), TimeUnit.SECONDS));
            }
        } finally {
            pool.shutdownNow();
        }

        for (MvcResult result : results) {
            assertThat(result.getResponse().getStatus()).isEqualTo(403);
            assertThat(code(result)).isEqualTo("SENDER_BLOCKED");
        }
        for (int i = 0; i < conversations.size(); i++) {
            assertThat(count("select count(*) from messages where conversation_id = ? and content = ?",
                    UUID.fromString(conversations.get(i)), "Engel sırasında yanıt " + i)).isZero();
        }
        assertThat(count("select count(*) from notifications where type = 'ANONYMOUS_REPLY'")).isEqualTo(notificationsBefore);
        assertThat(count("select count(*) from blocked_senders where profile_id = ? and anonymous_session_id = ?",
                profileId, sessionId)).isEqualTo(1);

        assertThat(postWithKey(unrelated, "/api/conversations/" + unrelatedConversation + "/replies",
                Map.of("content", "İlgisiz göndericinin yanıtı"), UUID.randomUUID().toString()).getResponse().getStatus()).isEqualTo(200);
        assertThat(postWithKey(sender, "/api/conversations/" + otherProfileConversation + "/replies",
                Map.of("content", "Başka profile çoklu yanıt"), UUID.randomUUID().toString()).getResponse().getStatus()).isEqualTo(200);

        assertThat(count("""
                select count(*) from pg_locks l
                join pg_stat_activity a on a.pid = l.pid
                where a.datname = current_database() and not l.granted
                """)).isZero();
    }

    @Test
    void adminReportListQueryCountRemainsBoundedForOneHundredReports() throws Exception {
        String username = unique("p25reports");
        TestClient reportOwner = owner(username);
        reportOwner.putRequest("/api/owner/settings", Map.of("visibilityMode", "AUTOMATIC_PUBLICATION"));
        for (int i = 0; i < 100; i++) {
            String id = submit(client(), username, "Yüz rapor " + i, UUID.randomUUID().toString());
            assertThat(client().postRequest("/api/public/reports", Map.of(
                    "conversationId", id, "reason", "SPAM", "details", "rapor " + i)).getResponse().getStatus()).isEqualTo(201);
        }
        TestClient admin = client();
        admin.login("phase25-admin@example.com", "Admin");
        assertThat(admin.json(admin.getRequest("/api/auth/me")).get("isAdmin").asBoolean()).isTrue();

        Map<Integer, Integer> counts = new LinkedHashMap<>();
        for (int wanted : List.of(1, 10, 30, 100)) {
            jdbc.update("""
                    update reports set status = 'OPEN'
                    where conversation_id in (select id from conversations where profile_id = (select id from profiles where username = ?))
                    """, username);
            jdbc.update("""
                    update reports set status = 'RESOLVED'
                    where id in (select id from reports where status = 'OPEN' order by created_at desc offset ?)
                    """, wanted);
            SqlStatementCounter.start();
            MvcResult result;
            try {
                result = admin.getRequest("/api/admin/reports?status=OPEN");
            } finally {
                // stopped below
            }
            int sql = SqlStatementCounter.stop().size();
            assertThat(result.getResponse().getStatus()).isEqualTo(200);
            assertThat(admin.json(result)).hasSize(wanted);
            counts.put(wanted, sql);
        }
        System.out.println("PHASE25_SQL admin_reports " + counts);
        assertThat(counts.get(100)).isEqualTo(counts.get(1));
        assertThat(counts.get(30)).isEqualTo(counts.get(1));
        assertThat(counts.get(10)).isEqualTo(counts.get(1));
    }
}
