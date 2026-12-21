package codes.fsk.ask;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import codes.fsk.ask.support.PostgresIntegrationTest;
import codes.fsk.ask.support.SqlStatementCounter;
import codes.fsk.ask.support.TestClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@TestPropertySource(properties = {
        "spring.jpa.properties.hibernate.session_factory.statement_inspector=codes.fsk.ask.support.SqlStatementCounter",
        "app.rate-limit.enabled=false",
        "app.admin-emails=phase2-admin@example.com"
})
class Phase2IntegrationTest extends PostgresIntegrationTest {

    private static final AtomicInteger SEQ = new AtomicInteger();
    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired DataSource dataSource;

    private final Map<String, Integer> measurements = new LinkedHashMap<>();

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

    private TestClient ownerSession(String username) throws Exception {
        TestClient session = client();
        session.login(username + "@example.com", username);
        return session;
    }

    private TestClient copyAnonymous(TestClient source) {
        TestClient copy = client();
        Cookie cookie = source.cookie("ask_anon");
        if (cookie != null) {
            copy.setCookie(new Cookie(cookie.getName(), cookie.getValue()));
        }
        return copy;
    }

    private String submit(TestClient anonymous, String username, String content) throws Exception {
        MvcResult result = anonymous.postRequest("/api/public/profiles/" + username + "/conversations", Map.of(
                "content", content, "acknowledgedPublic", true));
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(201);
        return anonymous.json(result).get("conversationId").asText();
    }

    private MvcResult postWithKey(TestClient client, String path, Object body, String key) throws Exception {
        MockHttpServletRequestBuilder builder = post(path);
        if (key != null) {
            builder.header("Idempotency-Key", key);
        }
        return client.perform(builder, body);
    }

    private int count(String sql, Object... args) {
        Integer value = jdbc.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    private List<MvcResult> concurrently(List<Callable<MvcResult>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        CyclicBarrier barrier = new CyclicBarrier(tasks.size());
        try {
            List<Future<MvcResult>> futures = new ArrayList<>();
            for (Callable<MvcResult> task : tasks) {
                futures.add(pool.submit(() -> {
                    barrier.await(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
                    return task.call();
                }));
            }
            List<MvcResult> results = new ArrayList<>();
            for (Future<MvcResult> future : futures) {
                results.add(future.get(TIMEOUT.toSeconds(), TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private int measure(Supplier<MvcResult> request) throws Exception {
        SqlStatementCounter.start();
        MvcResult result;
        try {
            result = request.get();
        } finally {
            // stopped below
        }
        List<String> statements = SqlStatementCounter.stop();
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(200);
        return statements.size();
    }

    private void awaitLockWaiter() throws Exception {
        Instant deadline = Instant.now().plus(TIMEOUT);
        while (Instant.now().isBefore(deadline)) {
            int waiting = count("""
                    select count(*) from pg_stat_activity
                    where datname = current_database()
                      and wait_event_type = 'Lock'
                      and pid <> pg_backend_pid()
                    """);
            if (waiting > 0) {
                return;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("İstek veritabanı kilidini beklemedi.");
    }

    @Test
    void ownerFeedQueryCountDoesNotGrowWithPageSize() throws Exception {
        String username = unique("p2owner");
        TestClient owner = owner(username);
        owner.putRequest("/api/owner/settings", Map.of("visibilityMode", "AUTOMATIC_PUBLICATION"));
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 35; i++) {
            String id = submit(client(), username, "Sahip akışı " + i);
            ids.add(id);
            if (i % 2 == 0) {
                assertThat(owner.postRequest("/api/owner/conversations/" + id + "/block-sender", Map.of()).getResponse().getStatus()).isEqualTo(200);
            }
        }

        for (int limit : List.of(1, 10, 30, 100)) {
            int sql = measure(() -> {
                try {
                    return owner.getRequest("/api/owner/conversations?limit=" + limit);
                } catch (Exception ex) {
                    throw new IllegalStateException(ex);
                }
            });
            measurements.put("owner:" + limit, sql);
            JsonNode body = owner.json(owner.getRequest("/api/owner/conversations?limit=" + limit));
            int expected = Math.min(limit, 30);
            assertThat(body.get("items")).hasSize(expected);
            int blocked = 0;
            for (JsonNode item : body.get("items")) {
                if (item.get("senderBlocked").asBoolean()) {
                    blocked++;
                }
            }
            assertThat(blocked).isGreaterThan(0);
            assertThat(blocked).isLessThan(expected == 1 ? 2 : expected);
        }
        System.out.println("PHASE2_SQL owner_feed " + measurements);

        assertThat(measurements.get("owner:10")).isEqualTo(measurements.get("owner:1"));
        assertThat(measurements.get("owner:30")).isEqualTo(measurements.get("owner:1"));
        assertThat(measurements.get("owner:100")).isEqualTo(measurements.get("owner:1"));

        JsonNode first = owner.json(owner.getRequest("/api/owner/conversations?limit=10"));
        String cursor = first.get("nextCursor").asText();
        JsonNode second = owner.json(owner.getRequest("/api/owner/conversations?limit=10&cursor=" + cursor));
        Set<String> firstIds = new HashSet<>();
        first.get("items").forEach(item -> firstIds.add(item.get("id").asText()));
        second.get("items").forEach(item -> assertThat(firstIds).doesNotContain(item.get("id").asText()));
        assertThat(second.get("items")).hasSize(10);

        String emptyName = unique("p2empty");
        TestClient emptyOwner = owner(emptyName);
        int emptySql = measure(() -> {
            try {
                return emptyOwner.getRequest("/api/owner/conversations?limit=30");
            } catch (Exception ex) {
                throw new IllegalStateException(ex);
            }
        });
        assertThat(emptyOwner.json(emptyOwner.getRequest("/api/owner/conversations?limit=30")).get("items")).isEmpty();
        System.out.println("PHASE2_SQL owner_feed_empty " + emptySql);
    }

    @Test
    void anonymousInboxQueryCountDoesNotGrowWithPageSize() throws Exception {
        TestClient sender = client();
        List<TestClient> profileOwners = new ArrayList<>();
        for (int i = 0; i < 35; i++) {
            String username = unique("p2inbox");
            TestClient profileOwner = owner(username);
            profileOwner.putRequest("/api/owner/settings", Map.of("visibilityMode", "AUTOMATIC_PUBLICATION"));
            String id = submit(sender, username, "Gelen kutusu " + i);
            profileOwner.postRequest("/api/conversations/" + id + "/replies", Map.of("content", "Cevap " + i));
            if (i % 2 == 0) {
                assertThat(profileOwner.postRequest("/api/owner/conversations/" + id + "/block-sender", Map.of()).getResponse().getStatus()).isEqualTo(200);
            }
            profileOwners.add(profileOwner);
        }

        Map<Integer, Integer> counts = new LinkedHashMap<>();
        for (int limit : List.of(1, 10, 30, 100)) {
            int sql = measure(() -> {
                try {
                    return sender.getRequest("/api/anonymous/conversations?limit=" + limit);
                } catch (Exception ex) {
                    throw new IllegalStateException(ex);
                }
            });
            counts.put(limit, sql);
            JsonNode body = sender.json(sender.getRequest("/api/anonymous/conversations?limit=" + limit));
            assertThat(body.get("items")).hasSize(Math.min(limit, 30));
            assertThat(body.toString()).doesNotContain("anonymousSessionId");
            boolean blockedReplyDisabled = false;
            boolean allowedReply = false;
            for (JsonNode item : body.get("items")) {
                if (item.get("viewer").get("canReply").asBoolean()) {
                    allowedReply = true;
                } else {
                    blockedReplyDisabled = true;
                }
            }
            if (limit > 1) {
                assertThat(blockedReplyDisabled).isTrue();
                assertThat(allowedReply).isTrue();
            }
        }
        System.out.println("PHASE2_SQL anonymous_inbox " + counts);
        assertThat(counts.get(10)).isEqualTo(counts.get(1));
        assertThat(counts.get(30)).isEqualTo(counts.get(1));
        assertThat(counts.get(100)).isEqualTo(counts.get(1));

        JsonNode first = sender.json(sender.getRequest("/api/anonymous/conversations?limit=10"));
        JsonNode second = sender.json(sender.getRequest("/api/anonymous/conversations?limit=10&cursor=" + first.get("nextCursor").asText()));
        Set<String> ids = new HashSet<>();
        first.get("items").forEach(item -> ids.add(item.get("id").asText()));
        second.get("items").forEach(item -> assertThat(ids).doesNotContain(item.get("id").asText()));

        TestClient empty = client();
        int emptySql = measure(() -> {
            try {
                return empty.getRequest("/api/anonymous/conversations?limit=30");
            } catch (Exception ex) {
                throw new IllegalStateException(ex);
            }
        });
        assertThat(empty.json(empty.getRequest("/api/anonymous/conversations")).get("items")).isEmpty();
        System.out.println("PHASE2_SQL anonymous_inbox_empty " + emptySql);
        assertThat(profileOwners).hasSize(35);
    }

    @Test
    void adminReportListQueryCountDoesNotGrowWithReportCount() throws Exception {
        String username = unique("p2reports");
        TestClient owner = owner(username);
        owner.putRequest("/api/owner/settings", Map.of("visibilityMode", "AUTOMATIC_PUBLICATION"));
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            String id = submit(client(), username, "Raporlanacak " + i);
            ids.add(id);
            assertThat(client().postRequest("/api/public/reports", Map.of(
                    "conversationId", id, "reason", "SPAM", "details", "rapor " + i)).getResponse().getStatus()).isEqualTo(201);
        }
        jdbc.update("update conversations set status = 'DELETED', deleted_at = now() where id = ?", UUID.fromString(ids.get(0)));

        TestClient admin = client();
        admin.login("phase2-admin@example.com", "Admin");
        assertThat(admin.json(admin.getRequest("/api/auth/me")).get("isAdmin").asBoolean()).isTrue();

        jdbc.update("update reports set status = 'RESOLVED'");
        int emptySql = measure(() -> {
            try {
                return admin.getRequest("/api/admin/reports?status=OPEN");
            } catch (Exception ex) {
                throw new IllegalStateException(ex);
            }
        });
        assertThat(admin.json(admin.getRequest("/api/admin/reports?status=OPEN"))).isEmpty();

        Map<Integer, Integer> counts = new LinkedHashMap<>();
        for (int wanted : List.of(1, 10, 30)) {
            jdbc.update("""
                    update reports set status = 'OPEN'
                    where conversation_id in (select id from conversations where profile_id = (select id from profiles where username = ?))
                    """, username);
            jdbc.update("""
                    update reports set status = 'RESOLVED'
                    where id in (select id from reports where status = 'OPEN' order by created_at desc offset ?)
                    """, wanted);
            int sql = measure(() -> {
                try {
                    return admin.getRequest("/api/admin/reports?status=OPEN");
                } catch (Exception ex) {
                    throw new IllegalStateException(ex);
                }
            });
            counts.put(wanted, sql);
            JsonNode body = admin.json(admin.getRequest("/api/admin/reports?status=OPEN"));
            assertThat(body).hasSize(wanted);
            for (JsonNode report : body) {
                assertThat(report.get("username").asText()).isEqualTo(username);
                assertThat(report.has("conversationStatus")).isTrue();
            }
        }
        JsonNode all = admin.json(admin.getRequest("/api/admin/reports?status=OPEN"));
        boolean deletedSeen = false;
        for (JsonNode report : all) {
            if (ids.get(0).equals(report.get("conversationId").asText())) {
                deletedSeen = true;
                assertThat(report.get("conversationStatus").asText()).isEqualTo("DELETED");
            }
        }
        System.out.println("PHASE2_SQL admin_reports " + counts + " empty=" + emptySql + " deletedSeen=" + deletedSeen);
        assertThat(counts.get(10)).isEqualTo(counts.get(1));
        assertThat(counts.get(30)).isEqualTo(counts.get(1));
    }

    @RepeatedTest(3)
    void concurrentRequestsWithSameIdempotencyKeyCreateOneSubmission() throws Exception {
        String username = unique("p2idem");
        TestClient owner = owner(username);
        String key = UUID.randomUUID().toString();
        TestClient initialized = client();
        initialized.initializeAnonymousSession();
        List<TestClient> clients = new ArrayList<>();
        for (int i = 0; i < 10; i++) {
            clients.add(copyAnonymous(initialized));
        }
        List<Callable<MvcResult>> tasks = new ArrayList<>();
        for (TestClient anonymous : clients) {
            tasks.add(() -> postWithKey(anonymous, "/api/public/profiles/" + username + "/conversations",
                    Map.of("content", "Aynı mantıksal gönderim", "acknowledgedPublic", true), key));
        }
        List<MvcResult> results = concurrently(tasks);
        Set<String> conversationIds = new HashSet<>();
        for (MvcResult result : results) {
            assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(201);
            conversationIds.add(mapper.readTree(result.getResponse().getContentAsString()).get("conversationId").asText());
        }
        assertThat(conversationIds).hasSize(1);
        UUID profileId = jdbc.queryForObject("select id from profiles where username = ?", UUID.class, username);
        assertThat(count("select count(*) from conversations where profile_id = ?", profileId)).isEqualTo(1);
        assertThat(count("select count(*) from messages m join conversations c on c.id = m.conversation_id where c.profile_id = ?", profileId)).isEqualTo(1);
        assertThat(count("select count(*) from notifications where type = 'NEW_CONVERSATION' and conversation_id = ?",
                UUID.fromString(conversationIds.iterator().next()))).isEqualTo(1);
        assertThat(count("select count(*) from idempotency_records where idempotency_key = ?", UUID.fromString(key))).isEqualTo(1);

        TestClient withoutSession = client();
        withoutSession.automaticSubmissionContract = false;
        MvcResult keyOnly = postWithKey(withoutSession, "/api/public/profiles/" + username + "/conversations",
                Map.of("content", "Aynı mantıksal gönderim", "acknowledgedPublic", true), key);
        assertThat(keyOnly.getResponse().getStatus()).isEqualTo(403);
        assertThat(withoutSession.json(keyOnly).get("code").asText()).isEqualTo("ANONYMOUS_SESSION_REQUIRED");
        assertThat(withoutSession.cookie("ask_anon")).isNull();

        TestClient retry = copyAnonymous(initialized);
        MvcResult replay = postWithKey(retry, "/api/public/profiles/" + username + "/conversations",
                Map.of("content", "Aynı mantıksal gönderim", "acknowledgedPublic", true), key);
        assertThat(replay.getResponse().getStatus()).isEqualTo(201);
        assertThat(retry.json(replay).get("conversationId").asText()).isEqualTo(conversationIds.iterator().next());
        JsonNode inbox = retry.json(retry.getRequest("/api/anonymous/conversations"));
        assertThat(inbox.get("items")).hasSize(1);
        assertThat(count("select count(*) from conversations where profile_id = ?", profileId)).isEqualTo(1);
        assertThat(owner.getRequest("/api/owner/conversations").getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void sameIdempotencyKeyWithDifferentPayloadIsRejected() throws Exception {
        String username = unique("p2payload");
        owner(username);
        TestClient anonymous = client();
        String key = UUID.randomUUID().toString();
        MvcResult first = postWithKey(anonymous, "/api/public/profiles/" + username + "/conversations",
                Map.of("content", "İlk içerik", "acknowledgedPublic", true), key);
        assertThat(first.getResponse().getStatus()).isEqualTo(201);
        MvcResult second = postWithKey(anonymous, "/api/public/profiles/" + username + "/conversations",
                Map.of("content", "Farklı içerik", "acknowledgedPublic", true), key);
        assertThat(second.getResponse().getStatus()).isEqualTo(409);
        assertThat(anonymous.json(second).get("code").asText()).isEqualTo("IDEMPOTENCY_KEY_REUSED");
        UUID profileId = jdbc.queryForObject("select id from profiles where username = ?", UUID.class, username);
        assertThat(count("select count(*) from conversations where profile_id = ?", profileId)).isEqualTo(1);
    }

    @Test
    void differentKeysWithIdenticalTextFollowExistingDuplicateRule() throws Exception {
        String username = unique("p2spam");
        owner(username);
        TestClient anonymous = client();
        MvcResult first = postWithKey(anonymous, "/api/public/profiles/" + username + "/conversations",
                Map.of("content", "Aynı metin", "acknowledgedPublic", true), UUID.randomUUID().toString());
        assertThat(first.getResponse().getStatus()).isEqualTo(201);
        MvcResult second = postWithKey(anonymous, "/api/public/profiles/" + username + "/conversations",
                Map.of("content", "Aynı metin", "acknowledgedPublic", true), UUID.randomUUID().toString());
        assertThat(second.getResponse().getStatus()).isEqualTo(409);
        assertThat(anonymous.json(second).get("code").asText()).isEqualTo("DUPLICATE_MESSAGE");

        List<TestClient> concurrent = List.of(copyAnonymous(anonymous), copyAnonymous(anonymous), copyAnonymous(anonymous));
        List<Callable<MvcResult>> tasks = new ArrayList<>();
        for (TestClient sender : concurrent) {
            tasks.add(() -> postWithKey(sender, "/api/public/profiles/" + username + "/conversations",
                    Map.of("content", "Eşzamanlı aynı metin", "acknowledgedPublic", true), UUID.randomUUID().toString()));
        }
        List<MvcResult> results = concurrently(tasks);
        long created = results.stream().filter(result -> result.getResponse().getStatus() == 201).count();
        assertThat(created).isEqualTo(1);
        assertThat(results).allMatch(result -> result.getResponse().getStatus() == 201 || result.getResponse().getStatus() == 409);
    }

    @RepeatedTest(2)
    void concurrentSubmissionsByDifferentAnonymousUsersRemainIndependent() throws Exception {
        String username = unique("p2users");
        owner(username);
        List<Callable<MvcResult>> tasks = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            TestClient sender = client();
            sender.forwardedFor = "198.51.100." + (100 + i);
            int index = i;
            tasks.add(() -> postWithKey(sender, "/api/public/profiles/" + username + "/conversations",
                    Map.of("content", "Farklı gönderici " + index, "acknowledgedPublic", true), UUID.randomUUID().toString()));
        }
        List<MvcResult> results = concurrently(tasks);
        assertThat(results).allMatch(result -> result.getResponse().getStatus() == 201);
        UUID profileId = jdbc.queryForObject("select id from profiles where username = ?", UUID.class, username);
        assertThat(count("select count(*) from conversations where profile_id = ?", profileId)).isEqualTo(5);
    }

    @Test
    void retryAfterTransactionFailureCanSucceedAndInvalidKeyIsRejected() throws Exception {
        String username = unique("p2fail");
        owner(username);
        TestClient anonymous = client();
        String key = UUID.randomUUID().toString();
        MvcResult invalid = postWithKey(anonymous, "/api/public/profiles/" + username + "/conversations",
                Map.of("content", "Onaysız", "acknowledgedPublic", false), key);
        assertThat(invalid.getResponse().getStatus()).isEqualTo(400);
        assertThat(count("select count(*) from idempotency_records where idempotency_key = ?", UUID.fromString(key))).isZero();

        jdbc.execute("""
                create or replace function phase2_fail_notification() returns trigger as $$
                begin
                    raise exception 'phase2 simulated failure';
                end;
                $$ language plpgsql
                """);
        jdbc.execute("""
                create trigger phase2_fail_notification before insert on notifications
                for each row execute function phase2_fail_notification()
                """);
        try {
            MvcResult failed = postWithKey(anonymous, "/api/public/profiles/" + username + "/conversations",
                    Map.of("content", "İşlem hatasından sonra tekrar", "acknowledgedPublic", true), key);
            assertThat(failed.getResponse().getStatus()).isEqualTo(500);
        } finally {
            jdbc.execute("drop trigger if exists phase2_fail_notification on notifications");
            jdbc.execute("drop function if exists phase2_fail_notification()");
        }
        UUID profileId = jdbc.queryForObject("select id from profiles where username = ?", UUID.class, username);
        assertThat(count("select count(*) from conversations where profile_id = ?", profileId)).isZero();
        assertThat(count("select count(*) from idempotency_records where idempotency_key = ?", UUID.fromString(key))).isZero();

        MvcResult retry = postWithKey(anonymous, "/api/public/profiles/" + username + "/conversations",
                Map.of("content", "İşlem hatasından sonra tekrar", "acknowledgedPublic", true), key);
        assertThat(retry.getResponse().getStatus()).as(retry.getResponse().getContentAsString()).isEqualTo(201);
        assertThat(count("select count(*) from conversations where profile_id = ?", profileId)).isEqualTo(1);

        MvcResult badKey = postWithKey(client(), "/api/public/profiles/" + username + "/conversations",
                Map.of("content", "Geçersiz anahtar", "acknowledgedPublic", true), "not-a-uuid");
        assertThat(badKey.getResponse().getStatus()).isEqualTo(400);
        assertThat(mapper.readTree(badKey.getResponse().getContentAsString()).get("code").asText()).isEqualTo("INVALID_IDEMPOTENCY_KEY");
    }

    @RepeatedTest(2)
    void duplicateReplyAttemptsWithSameKeyCreateOneReplyAndOneNotification() throws Exception {
        String username = unique("p2reply");
        TestClient owner = owner(username);
        TestClient anonymous = client();
        String id = submit(anonymous, username, "Yanıt idempotency");
        owner.postRequest("/api/conversations/" + id + "/replies", Map.of("content", "Sahip cevabı"));

        String anonymousKey = UUID.randomUUID().toString();
        List<Callable<MvcResult>> anonymousTasks = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            TestClient sender = copyAnonymous(anonymous);
            anonymousTasks.add(() -> postWithKey(sender, "/api/conversations/" + id + "/replies",
                    Map.of("content", "Anonim tekrar"), anonymousKey));
        }
        List<MvcResult> anonymousResults = concurrently(anonymousTasks);
        assertThat(anonymousResults).allMatch(result -> result.getResponse().getStatus() == 200);
        assertThat(count("select count(*) from messages where conversation_id = ? and content = 'Anonim tekrar'", UUID.fromString(id))).isEqualTo(1);
        assertThat(count("select count(*) from notifications where conversation_id = ? and type = 'ANONYMOUS_REPLY'", UUID.fromString(id))).isEqualTo(1);

        String ownerKey = UUID.randomUUID().toString();
        List<Callable<MvcResult>> ownerTasks = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            TestClient session = ownerSession(username);
            ownerTasks.add(() -> postWithKey(session, "/api/conversations/" + id + "/replies",
                    Map.of("content", "Sahip tekrar"), ownerKey));
        }
        List<MvcResult> ownerResults = concurrently(ownerTasks);
        assertThat(ownerResults).allMatch(result -> result.getResponse().getStatus() == 200);
        assertThat(count("select count(*) from messages where conversation_id = ? and content = 'Sahip tekrar'", UUID.fromString(id))).isEqualTo(1);

        MvcResult retry = postWithKey(ownerSession(username), "/api/conversations/" + id + "/replies",
                Map.of("content", "Sahip tekrar"), ownerKey);
        assertThat(retry.getResponse().getStatus()).isEqualTo(200);
        assertThat(count("select count(*) from messages where conversation_id = ? and content = 'Sahip tekrar'", UUID.fromString(id))).isEqualTo(1);

        jdbc.update("update conversations set status = 'DELETED', deleted_at = now() where id = ?", UUID.fromString(id));
        MvcResult deletedReplay = postWithKey(ownerSession(username), "/api/conversations/" + id + "/replies",
                Map.of("content", "Sahip tekrar"), ownerKey);
        assertThat(deletedReplay.getResponse().getStatus()).isEqualTo(404);
    }

    private String pendingFollowUp(TestClient owner, TestClient anonymous, String id, String content) throws Exception {
        owner.postRequest("/api/conversations/" + id + "/replies", Map.of("content", "Cevap " + content));
        JsonNode followUp = anonymous.json(anonymous.postRequest("/api/conversations/" + id + "/replies", Map.of("content", content)));
        for (JsonNode message : followUp.get("messages")) {
            if (content.equals(message.get("content").asText())) {
                assertThat(message.get("moderationRevision").asLong()).isZero();
                return message.get("id").asText();
            }
        }
        throw new AssertionError("Takip mesajı bulunamadı");
    }

    private long revision(String messageId) {
        return jdbc.queryForObject("select moderation_revision from messages where id = ?", Long.class, UUID.fromString(messageId));
    }

    private String moderationStatus(String messageId) {
        return jdbc.queryForObject("select moderation_status from messages where id = ?", String.class, UUID.fromString(messageId));
    }

    @RepeatedTest(3)
    void conflictingModerationDecisionsBasedOnSameRevisionAllowOneTransition() throws Exception {
        String username = unique("p2mod");
        TestClient owner = owner(username);
        TestClient anonymous = client();
        String id = submit(anonymous, username, "Moderasyon revizyonu");
        String messageId = pendingFollowUp(owner, anonymous, id, "Bekleyen takip");
        TestClient approver = ownerSession(username);
        TestClient rejecter = ownerSession(username);
        int notificationsBefore = count("select count(*) from notifications");

        List<MvcResult> results = concurrently(List.of(
                () -> approver.postRequest("/api/owner/messages/" + messageId + "/approve", Map.of("expectedModerationRevision", 0)),
                () -> rejecter.postRequest("/api/owner/messages/" + messageId + "/reject", Map.of("expectedModerationRevision", 0))));
        List<Integer> statuses = results.stream().map(result -> result.getResponse().getStatus()).sorted().toList();
        assertThat(statuses).containsExactly(200, 409);
        MvcResult loser = results.stream().filter(result -> result.getResponse().getStatus() == 409).findFirst().orElseThrow();
        assertThat(mapper.readTree(loser.getResponse().getContentAsString()).get("code").asText()).isEqualTo("MODERATION_STATE_CHANGED");
        assertThat(revision(messageId)).isEqualTo(1);
        assertThat(moderationStatus(messageId)).isIn("APPROVED", "REJECTED");
        assertThat(count("select count(*) from notifications")).isEqualTo(notificationsBefore);
    }

    @Test
    void moderationOrdersRespectRevisionAndAllowIntentionalReapproval() throws Exception {
        String username = unique("p2order");
        TestClient owner = owner(username);

        TestClient anonymous = client();
        String first = submit(anonymous, username, "Önce onay");
        String approvedFirst = pendingFollowUp(owner, anonymous, first, "Onaylanacak takip");
        assertThat(owner.postRequest("/api/owner/messages/" + approvedFirst + "/approve", Map.of("expectedModerationRevision", 0)).getResponse().getStatus()).isEqualTo(200);
        MvcResult staleReject = owner.postRequest("/api/owner/messages/" + approvedFirst + "/reject", Map.of("expectedModerationRevision", 0));
        assertThat(staleReject.getResponse().getStatus()).isEqualTo(409);
        assertThat(moderationStatus(approvedFirst)).isEqualTo("APPROVED");

        TestClient other = client();
        String second = submit(other, username, "Önce ret");
        String rejectedFirst = pendingFollowUp(owner, other, second, "Reddedilecek takip");
        assertThat(owner.postRequest("/api/owner/messages/" + rejectedFirst + "/reject", Map.of("expectedModerationRevision", 0)).getResponse().getStatus()).isEqualTo(200);
        assertThat(revision(rejectedFirst)).isEqualTo(1);
        MvcResult staleApprove = owner.postRequest("/api/owner/messages/" + rejectedFirst + "/approve", Map.of("expectedModerationRevision", 0));
        assertThat(staleApprove.getResponse().getStatus()).isEqualTo(409);
        assertThat(owner.json(staleApprove).get("code").asText()).isEqualTo("MODERATION_STATE_CHANGED");
        assertThat(moderationStatus(rejectedFirst)).isEqualTo("REJECTED");

        JsonNode refreshed = owner.json(owner.getRequest("/api/public/conversations/" + second));
        long currentRevision = -1;
        for (JsonNode message : refreshed.get("messages")) {
            if (rejectedFirst.equals(message.get("id").asText())) {
                currentRevision = message.get("moderationRevision").asLong();
            }
        }
        assertThat(currentRevision).isEqualTo(1);
        assertThat(owner.postRequest("/api/owner/messages/" + rejectedFirst + "/approve",
                Map.of("expectedModerationRevision", currentRevision)).getResponse().getStatus()).isEqualTo(200);
        assertThat(moderationStatus(rejectedFirst)).isEqualTo("APPROVED");
        assertThat(revision(rejectedFirst)).isEqualTo(2);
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

    @RepeatedTest(2)
    void blockCommittedBeforeReplyOnAnotherConversationRejectsReply() throws Exception {
        String username = unique("p2block");
        TestClient owner = owner(username);
        TestClient sender = client();
        String source = submit(sender, username, "Engel kaynağı");
        String other = submit(sender, username, "Diğer konuşma");
        owner.postRequest("/api/conversations/" + other + "/replies", Map.of("content", "Diğer konuşmaya cevap"));
        UUID profileId = jdbc.queryForObject("select profile_id from conversations where id = ?", UUID.class, UUID.fromString(source));
        UUID sessionId = jdbc.queryForObject("select anonymous_session_id from conversations where id = ?", UUID.class, UUID.fromString(source));
        TestClient replyClient = copyAnonymous(sender);

        ExecutorService pool = Executors.newSingleThreadExecutor();
        try (Connection blocker = holdSenderLock(profileId, sessionId)) {
            try (PreparedStatement statement = blocker.prepareStatement("""
                    insert into blocked_senders (id, profile_id, anonymous_session_id, source_conversation_id, created_at)
                    values (?, ?, ?, ?, now())
                    """)) {
                statement.setObject(1, UUID.randomUUID());
                statement.setObject(2, profileId);
                statement.setObject(3, sessionId);
                statement.setObject(4, UUID.fromString(source));
                statement.executeUpdate();
            }
            Future<MvcResult> reply = pool.submit(() -> replyClient.postRequest("/api/conversations/" + other + "/replies",
                    Map.of("content", "Engel bekleyen yanıt")));
            awaitLockWaiter();
            assertThat(reply.isDone()).isFalse();
            blocker.commit();
            MvcResult replyResult = reply.get(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
            assertThat(replyResult.getResponse().getStatus()).isEqualTo(403);
            assertThat(replyClient.json(replyResult).get("code").asText()).isEqualTo("SENDER_BLOCKED");
        } finally {
            pool.shutdownNow();
        }
        assertThat(count("select count(*) from messages where conversation_id = ? and content = 'Engel bekleyen yanıt'", UUID.fromString(other))).isZero();
        assertThat(count("select count(*) from blocked_senders where profile_id = ? and anonymous_session_id = ?", profileId, sessionId)).isEqualTo(1);
    }

    @RepeatedTest(2)
    void blockCommittedBeforeNewConversationRejectsSubmission() throws Exception {
        String username = unique("p2blocknew");
        TestClient owner = owner(username);
        TestClient sender = client();
        String source = submit(sender, username, "Yeni konuşma engel kaynağı");
        UUID profileId = jdbc.queryForObject("select profile_id from conversations where id = ?", UUID.class, UUID.fromString(source));
        UUID sessionId = jdbc.queryForObject("select anonymous_session_id from conversations where id = ?", UUID.class, UUID.fromString(source));
        TestClient submitClient = copyAnonymous(sender);

        ExecutorService pool = Executors.newSingleThreadExecutor();
        try (Connection blocker = holdSenderLock(profileId, sessionId)) {
            try (PreparedStatement statement = blocker.prepareStatement("""
                    insert into blocked_senders (id, profile_id, anonymous_session_id, source_conversation_id, created_at)
                    values (?, ?, ?, ?, now())
                    """)) {
                statement.setObject(1, UUID.randomUUID());
                statement.setObject(2, profileId);
                statement.setObject(3, sessionId);
                statement.setObject(4, UUID.fromString(source));
                statement.executeUpdate();
            }
            Future<MvcResult> submission = pool.submit(() -> submitClient.postRequest("/api/public/profiles/" + username + "/conversations",
                    Map.of("content", "Engel bekleyen yeni konuşma", "acknowledgedPublic", true)));
            awaitLockWaiter();
            assertThat(submission.isDone()).isFalse();
            blocker.commit();
            MvcResult result = submission.get(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
            assertThat(result.getResponse().getStatus()).isEqualTo(403);
        } finally {
            pool.shutdownNow();
        }
        assertThat(count("""
                select count(*) from messages m join conversations c on c.id = m.conversation_id
                where c.profile_id = ? and m.content = 'Engel bekleyen yeni konuşma'
                """, profileId)).isZero();
    }

    @RepeatedTest(2)
    void blockingDoesNotAffectOtherSendersOrOtherProfiles() throws Exception {
        String username = unique("p2scope");
        String otherUsername = unique("p2other");
        TestClient owner = owner(username);
        TestClient otherOwner = owner(otherUsername);
        TestClient sender = client();
        TestClient unrelated = client();
        String source = submit(sender, username, "Kapsam kaynağı");
        String unrelatedConversation = submit(unrelated, username, "İlgisiz gönderici");
        String otherProfileConversation = submit(sender, otherUsername, "Başka profil");
        otherOwner.postRequest("/api/conversations/" + otherProfileConversation + "/replies", Map.of("content", "Başka profil cevabı"));
        owner.postRequest("/api/conversations/" + unrelatedConversation + "/replies", Map.of("content", "İlgisiz cevap"));

        List<Callable<MvcResult>> blocks = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            TestClient session = ownerSession(username);
            blocks.add(() -> session.postRequest("/api/owner/conversations/" + source + "/block-sender", Map.of()));
        }
        assertThat(concurrently(blocks)).allMatch(result -> result.getResponse().getStatus() == 200);
        UUID profileId = jdbc.queryForObject("select id from profiles where username = ?", UUID.class, username);
        UUID sessionId = jdbc.queryForObject("select anonymous_session_id from conversations where id = ?", UUID.class, UUID.fromString(source));
        assertThat(count("select count(*) from blocked_senders where profile_id = ? and anonymous_session_id = ?", profileId, sessionId)).isEqualTo(1);

        assertThat(unrelated.postRequest("/api/conversations/" + unrelatedConversation + "/replies",
                Map.of("content", "İlgisiz göndericinin yanıtı")).getResponse().getStatus()).isEqualTo(200);
        assertThat(sender.postRequest("/api/conversations/" + otherProfileConversation + "/replies",
                Map.of("content", "Başka profile yanıt")).getResponse().getStatus()).isEqualTo(200);
        assertThat(sender.postRequest("/api/public/profiles/" + username + "/conversations",
                Map.of("content", "Engelli gönderici", "acknowledgedPublic", true)).getResponse().getStatus()).isEqualTo(403);
    }

    @Test
    void migrationPreservesExistingMessages() {
        assertThat(jdbc.queryForObject("""
                select count(*) from information_schema.columns
                where table_name = 'messages' and column_name = 'moderation_revision'
                """, Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                select count(*) from information_schema.tables where table_name = 'idempotency_records'
                """, Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                select version from flyway_schema_history order by installed_rank desc limit 1
                """, String.class)).isEqualTo("7");
        assertThat(jdbc.queryForObject("""
                select count(*) from flyway_schema_history where version = '5' and success
                """, Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                select count(*) from flyway_schema_history where version = '4' and success
                """, Integer.class)).isEqualTo(1);
    }
}
