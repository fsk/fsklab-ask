package codes.fsk.ask;

import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import static org.assertj.core.api.Assertions.assertThat;

import codes.fsk.ask.support.PostgresIntegrationTest;
import codes.fsk.ask.support.TestClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

class ConcurrencyIntegrationTest extends PostgresIntegrationTest {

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

    private TestClient copy(TestClient source) throws Exception {
        TestClient copy = client();
        copy.login(unique("copy") + "@example.com", "Kopya");
        for (String name : List.of("ask_anon", "ask_session", "XSRF-TOKEN")) {
            Cookie cookie = source.cookie(name);
            if (cookie != null) {
                copy.setCookie(new Cookie(cookie.getName(), cookie.getValue()));
            }
        }
        return copy;
    }

    private TestClient ownerCopy(TestClient owner, String username) throws Exception {
        TestClient copy = client();
        copy.login(username + "@example.com", username);
        return copy;
    }

    private String submit(TestClient anonymous, String username, String content) throws Exception {
        MvcResult result = anonymous.postRequest("/api/public/profiles/" + username + "/conversations", Map.of(
                "content", content, "acknowledgedPublic", true));
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(201);
        return anonymous.json(result).get("conversationId").asText();
    }

    private void publish(TestClient owner, String id) throws Exception {
        MvcResult result = owner.postRequest("/api/owner/conversations/" + id + "/approve", Map.of());
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
    }

    private String status(String id) {
        return jdbc.queryForObject("select status from conversations where id = ?", String.class, UUID.fromString(id));
    }

    private boolean closed(String id) {
        return Boolean.TRUE.equals(jdbc.queryForObject("select closed from conversations where id = ?", Boolean.class, UUID.fromString(id)));
    }

    private int count(String sql, Object... args) {
        Integer value = jdbc.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    private int messageCount(String id) {
        return count("select count(*) from messages where conversation_id = ?", UUID.fromString(id));
    }

    private List<Integer> concurrently(List<Callable<Integer>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        CyclicBarrier barrier = new CyclicBarrier(tasks.size());
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (Callable<Integer> task : tasks) {
                futures.add(pool.submit(() -> {
                    barrier.await(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
                    return task.call();
                }));
            }
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> future : futures) {
                statuses.add(future.get(TIMEOUT.toSeconds(), TimeUnit.SECONDS));
            }
            return statuses;
        } finally {
            pool.shutdownNow();
        }
    }

    private Connection lockConversationRow(String id) throws Exception {
        Connection connection = dataSource.getConnection();
        connection.setAutoCommit(false);
        try (PreparedStatement statement = connection.prepareStatement(
                "select id from conversations where id = ? for update")) {
            statement.setObject(1, UUID.fromString(id));
            statement.executeQuery().close();
        }
        return connection;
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
        throw new AssertionError("İstek konuşma satırı kilidini beklemedi.");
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
        throw new AssertionError("Beklenen sayıda istek kilit beklemedi: " + expected);
    }

    private <T> Future<T> start(ExecutorService pool, Supplier<T> action) {
        return pool.submit(action::get);
    }

    private int statusOf(Supplier<MvcResult> request) {
        try {
            return request.get().getResponse().getStatus();
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private MvcResult call(Supplier<MvcResult> request) {
        return request.get();
    }

    @RepeatedTest(3)
    void replyWaitingBehindDeletionDoesNotRestoreDeletedConversation() throws Exception {
        assertMutationBeforeReply("delete", "DELETED");
    }

    @RepeatedTest(3)
    void replyWaitingBehindHidingDoesNotRestoreHiddenConversation() throws Exception {
        assertMutationBeforeReply("hide", "HIDDEN");
    }

    @RepeatedTest(3)
    void replyWaitingBehindClosingDoesNotReopenConversation() throws Exception {
        assertMutationBeforeReply("close", null);
    }

    private void assertMutationBeforeReply(String mutation, String expectedStatus) throws Exception {
        String username = unique("kilit");
        TestClient owner = owner(username);
        TestClient anonymous = client();
        String id = submit(anonymous, username, "Kilitlenecek konuşma " + mutation);
        publish(owner, id);
        TestClient replyClient = ownerCopy(owner, username);
        TestClient mutationClient = ownerCopy(owner, username);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try (Connection blocker = lockConversationRow(id)) {
            Future<Integer> reply = start(pool, () -> statusOf(() -> {
                try {
                    return replyClient.postRequest("/api/conversations/" + id + "/replies",
                            Map.of("content", "Bekleyen yanıt " + mutation));
                } catch (Exception ex) {
                    throw new IllegalStateException(ex);
                }
            }));
            awaitLockWaiter();

            if ("delete".equals(mutation)) {
                blocker.prepareStatement("update conversations set status = 'DELETED', closed = true, deleted_at = now() where id = '"
                        + UUID.fromString(id) + "'").executeUpdate();
            } else if ("hide".equals(mutation)) {
                blocker.prepareStatement("update conversations set status = 'HIDDEN', hidden_at = now(), pinned = false where id = '"
                        + UUID.fromString(id) + "'").executeUpdate();
            } else {
                blocker.prepareStatement("update conversations set closed = true, closed_at = now(), closed_by = 'OWNER' where id = '"
                        + UUID.fromString(id) + "'").executeUpdate();
            }
            blocker.commit();

            int replyStatus = reply.get(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
            if ("delete".equals(mutation)) {
                assertThat(replyStatus).isEqualTo(404);
                assertThat(status(id)).isEqualTo("DELETED");
                assertThat(client().getRequest("/api/public/conversations/" + id).getResponse().getStatus()).isEqualTo(404);
                assertThat(messageCount(id)).isEqualTo(1);
            } else if ("hide".equals(mutation)) {
                assertThat(replyStatus).isEqualTo(200);
                assertThat(status(id)).isEqualTo(expectedStatus);
                assertThat(client().getRequest("/api/public/conversations/" + id).getResponse().getStatus()).isEqualTo(404);
            } else {
                assertThat(replyStatus).isEqualTo(409);
                assertThat(closed(id)).isTrue();
                assertThat(messageCount(id)).isEqualTo(1);
            }
        } finally {
            pool.shutdownNow();
        }
        assertThat(mutationClient).isNotNull();
    }

    @RepeatedTest(3)
    void deletionHidingAndClosingAfterReplyRemainEffective() throws Exception {
        String username = unique("sonra");
        TestClient owner = owner(username);
        for (String mutation : List.of("delete", "hide", "close")) {
            String id = submit(client(), username, "Önce yanıt " + mutation);
            publish(owner, id);
            MvcResult reply = owner.postRequest("/api/conversations/" + id + "/replies", Map.of("content", "Yanıt " + mutation));
            assertThat(reply.getResponse().getStatus()).isEqualTo(200);

            if ("delete".equals(mutation)) {
                assertThat(owner.deleteRequest("/api/owner/conversations/" + id).getResponse().getStatus()).isEqualTo(204);
                assertThat(status(id)).isEqualTo("DELETED");
                assertThat(client().getRequest("/api/public/conversations/" + id).getResponse().getStatus()).isEqualTo(404);
            } else if ("hide".equals(mutation)) {
                assertThat(owner.postRequest("/api/owner/conversations/" + id + "/hide", Map.of()).getResponse().getStatus()).isEqualTo(200);
                assertThat(status(id)).isEqualTo("HIDDEN");
                assertThat(client().getRequest("/api/public/conversations/" + id).getResponse().getStatus()).isEqualTo(404);
            } else {
                assertThat(owner.postRequest("/api/conversations/" + id + "/end", Map.of()).getResponse().getStatus()).isEqualTo(200);
                assertThat(closed(id)).isTrue();
                MvcResult late = owner.postRequest("/api/conversations/" + id + "/replies", Map.of("content", "Geç yanıt"));
                assertThat(late.getResponse().getStatus()).isEqualTo(409);
            }
        }
    }

    @RepeatedTest(3)
    void concurrentReplyAndVisibilityChangesKeepFinalStateConsistent() throws Exception {
        String username = unique("yaris");
        TestClient owner = owner(username);
        for (String mutation : List.of("delete", "hide", "close")) {
            String id = submit(client(), username, "Eşzamanlı " + mutation);
            publish(owner, id);
            TestClient replyClient = ownerCopy(owner, username);
            TestClient mutationClient = ownerCopy(owner, username);
            int before = messageCount(id);

            List<Integer> statuses = concurrently(List.of(
                    () -> replyClient.postRequest("/api/conversations/" + id + "/replies",
                            Map.of("content", "Eşzamanlı yanıt " + mutation)).getResponse().getStatus(),
                    () -> switch (mutation) {
                        case "delete" -> mutationClient.deleteRequest("/api/owner/conversations/" + id).getResponse().getStatus();
                        case "hide" -> mutationClient.postRequest("/api/owner/conversations/" + id + "/hide", Map.of()).getResponse().getStatus();
                        default -> mutationClient.postRequest("/api/conversations/" + id + "/end", Map.of()).getResponse().getStatus();
                    }));

            if ("delete".equals(mutation)) {
                assertThat(statuses.get(1)).isEqualTo(204);
                assertThat(status(id)).isEqualTo("DELETED");
                assertThat(closed(id)).isTrue();
                assertThat(client().getRequest("/api/public/conversations/" + id).getResponse().getStatus()).isEqualTo(404);
            } else if ("hide".equals(mutation)) {
                assertThat(statuses.get(1)).isEqualTo(200);
                assertThat(status(id)).isEqualTo("HIDDEN");
                assertThat(client().getRequest("/api/public/conversations/" + id).getResponse().getStatus()).isEqualTo(404);
            } else {
                assertThat(statuses.get(1)).isEqualTo(200);
                assertThat(closed(id)).isTrue();
                if (statuses.get(0) == 409) {
                    assertThat(messageCount(id)).isEqualTo(before);
                }
            }
            assertThat(statuses.get(0)).isIn(200, 404, 409);
        }
    }

    @RepeatedTest(3)
    void concurrentOwnerRepliesReceiveDistinctPositions() throws Exception {
        String username = unique("konum");
        TestClient owner = owner(username);
        String id = submit(client(), username, "Konum sorusu");
        publish(owner, id);

        int replies = 6;
        List<Callable<Integer>> tasks = new ArrayList<>();
        List<TestClient> clients = new ArrayList<>();
        for (int i = 0; i < replies; i++) {
            clients.add(ownerCopy(owner, username));
        }
        for (int i = 0; i < replies; i++) {
            TestClient replyClient = clients.get(i);
            int index = i;
            tasks.add(() -> replyClient.postRequest("/api/conversations/" + id + "/replies",
                    Map.of("content", "Bağımsız sahip yanıtı " + index)).getResponse().getStatus());
        }
        List<Integer> statuses = concurrently(tasks);
        assertThat(statuses).containsOnly(200);

        List<Integer> positions = jdbc.queryForList(
                "select position from messages where conversation_id = ? order by position",
                Integer.class, UUID.fromString(id));
        assertThat(positions).hasSize(replies + 1);
        assertThat(positions).doesNotHaveDuplicates();
        for (int i = 0; i < positions.size(); i++) {
            assertThat(positions.get(i)).isEqualTo(i);
        }
    }

    @RepeatedTest(3)
    void concurrentProfileViewsSucceedAndStoreOneDailyView() throws Exception {
        String username = unique("goruntuleme");
        owner(username);
        UUID profileId = jdbc.queryForObject("select id from profiles where username = ?", UUID.class, username);

        List<Callable<Integer>> tasks = new ArrayList<>();
        List<TestClient> visitors = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            TestClient visitor = client();
            visitor.forwardedFor = "198.51.100.77";
            visitors.add(visitor);
        }
        for (TestClient visitor : visitors) {
            tasks.add(() -> visitor.postRequest("/api/public/profiles/" + username + "/views", Map.of()).getResponse().getStatus());
        }
        List<Integer> statuses = concurrently(tasks);
        assertThat(statuses).containsOnly(204);
        assertThat(count("select count(*) from profile_views where profile_id = ?", profileId)).isEqualTo(1);
    }

    @RepeatedTest(3)
    void concurrentAuthenticationStatusRequestsSucceedAndStoreOneActivity() throws Exception {
        String username = unique("etkinlik");
        owner(username);
        UUID userId = jdbc.queryForObject("select user_id from profiles where username = ?", UUID.class, username);
        jdbc.update("delete from user_activity where user_id = ?", userId);

        List<TestClient> clients = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            clients.add(ownerCopy(null, username));
        }
        List<Callable<Integer>> tasks = new ArrayList<>();
        for (TestClient session : clients) {
            tasks.add(() -> session.getRequest("/api/auth/me").getResponse().getStatus());
        }
        List<Integer> statuses = concurrently(tasks);
        assertThat(statuses).containsOnly(200);
        assertThat(count("select count(*) from user_activity where user_id = ?", userId)).isEqualTo(1);
    }

    @RepeatedTest(3)
    void concurrentApprovalAndRejectionDoNotBothOverrideEachOtherSilently() throws Exception {
        String username = unique("moderasyon");
        TestClient owner = owner(username);
        TestClient anonymous = client();
        String id = submit(anonymous, username, "Moderasyon sorusu");
        owner.postRequest("/api/conversations/" + id + "/replies", Map.of("content", "Moderasyon cevabı"));
        JsonNode followUp = anonymous.json(anonymous.postRequest("/api/conversations/" + id + "/replies",
                Map.of("content", "Bekleyen takip mesajı")));
        String messageId = followUp.get("messages").get(2).get("id").asText();
        assertThat(jdbc.queryForObject("select moderation_status from messages where id = ?", String.class, UUID.fromString(messageId)))
                .isEqualTo("PENDING");

        TestClient approver = ownerCopy(owner, username);
        TestClient rejecter = ownerCopy(owner, username);
        int notificationsBefore = count("select count(*) from notifications");

        List<Integer> statuses = concurrently(List.of(
                () -> approver.postRequest("/api/owner/messages/" + messageId + "/approve", Map.of("expectedModerationRevision", 0)).getResponse().getStatus(),
                () -> rejecter.postRequest("/api/owner/messages/" + messageId + "/reject", Map.of("expectedModerationRevision", 0)).getResponse().getStatus()));

        String moderation = jdbc.queryForObject("select moderation_status from messages where id = ?", String.class,
                UUID.fromString(messageId));
        assertThat(statuses.stream().sorted().toList()).containsExactly(200, 409);
        assertThat(moderation).isIn("APPROVED", "REJECTED");
        assertThat(jdbc.queryForObject("select moderation_revision from messages where id = ?", Long.class, UUID.fromString(messageId)))
                .isEqualTo(1L);
        assertThat(count("select count(*) from notifications")).isEqualTo(notificationsBefore);
        assertThat(count("""
                select count(*) from (
                    select position from messages where conversation_id = ? group by position having count(*) > 1
                ) duplicates
                """, UUID.fromString(id))).isZero();
    }

    @Test
    void rejectionAfterApprovalReturnsConflictAndKeepsApproval() throws Exception {
        String username = unique("onayonce");
        TestClient owner = owner(username);
        TestClient anonymous = client();
        String id = submit(anonymous, username, "Önce onay");
        owner.postRequest("/api/conversations/" + id + "/replies", Map.of("content", "Cevap"));
        JsonNode followUp = anonymous.json(anonymous.postRequest("/api/conversations/" + id + "/replies", Map.of("content", "Takip")));
        String messageId = followUp.get("messages").get(2).get("id").asText();

        assertThat(owner.postRequest("/api/owner/messages/" + messageId + "/approve", Map.of("expectedModerationRevision", 0)).getResponse().getStatus()).isEqualTo(200);
        MvcResult rejection = owner.postRequest("/api/owner/messages/" + messageId + "/reject", Map.of("expectedModerationRevision", 1));
        assertThat(rejection.getResponse().getStatus()).isEqualTo(409);
        assertThat(owner.json(rejection).get("code").asText()).isEqualTo("MESSAGE_ALREADY_MODERATED");
        MvcResult staleRejection = owner.postRequest("/api/owner/messages/" + messageId + "/reject", Map.of("expectedModerationRevision", 0));
        assertThat(staleRejection.getResponse().getStatus()).isEqualTo(409);
        assertThat(owner.json(staleRejection).get("code").asText()).isEqualTo("MODERATION_STATE_CHANGED");
        assertThat(jdbc.queryForObject("select moderation_status from messages where id = ?", String.class, UUID.fromString(messageId)))
                .isEqualTo("APPROVED");
    }

    @Test
    void rejectedMessageCanStillBeApprovedLater() throws Exception {
        String username = unique("retonce");
        TestClient owner = owner(username);
        TestClient anonymous = client();
        String id = submit(anonymous, username, "Önce ret");
        owner.postRequest("/api/conversations/" + id + "/replies", Map.of("content", "Cevap"));
        JsonNode followUp = anonymous.json(anonymous.postRequest("/api/conversations/" + id + "/replies", Map.of("content", "Takip")));
        String messageId = followUp.get("messages").get(2).get("id").asText();

        assertThat(owner.postRequest("/api/owner/messages/" + messageId + "/reject", Map.of("expectedModerationRevision", 0)).getResponse().getStatus()).isEqualTo(200);
        MvcResult staleApproval = owner.postRequest("/api/owner/messages/" + messageId + "/approve", Map.of("expectedModerationRevision", 0));
        assertThat(staleApproval.getResponse().getStatus()).isEqualTo(409);
        assertThat(owner.json(staleApproval).get("code").asText()).isEqualTo("MODERATION_STATE_CHANGED");
        assertThat(owner.postRequest("/api/owner/messages/" + messageId + "/approve", Map.of("expectedModerationRevision", 1)).getResponse().getStatus()).isEqualTo(200);
        assertThat(jdbc.queryForObject("select moderation_status from messages where id = ?", String.class, UUID.fromString(messageId)))
                .isEqualTo("APPROVED");
    }

    @RepeatedTest(3)
    void approvalWaitingBehindRejectionObservesRejectedState() throws Exception {
        String username = unique("sirali");
        TestClient owner = owner(username);
        TestClient anonymous = client();
        String id = submit(anonymous, username, "Sıralı moderasyon");
        owner.postRequest("/api/conversations/" + id + "/replies", Map.of("content", "Cevap"));
        JsonNode followUp = anonymous.json(anonymous.postRequest("/api/conversations/" + id + "/replies", Map.of("content", "Takip mesajı")));
        String messageId = followUp.get("messages").get(2).get("id").asText();
        TestClient approver = ownerCopy(owner, username);

        ExecutorService pool = Executors.newSingleThreadExecutor();
        try (Connection blocker = lockConversationRow(id)) {
            Future<MvcResult> approval = start(pool, () -> call(() -> {
                try {
                    return approver.postRequest("/api/owner/messages/" + messageId + "/approve", Map.of("expectedModerationRevision", 0));
                } catch (Exception ex) {
                    throw new IllegalStateException(ex);
                }
            }));
            awaitLockWaiter();
            try (PreparedStatement statement = blocker.prepareStatement(
                    "update messages set moderation_status = 'REJECTED', moderation_revision = moderation_revision + 1 where id = ?")) {
                statement.setObject(1, UUID.fromString(messageId));
                statement.executeUpdate();
            }
            blocker.commit();
            MvcResult approvalResult = approval.get(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
            assertThat(approvalResult.getResponse().getStatus()).isEqualTo(409);
            assertThat(approver.json(approvalResult).get("code").asText()).isEqualTo("MODERATION_STATE_CHANGED");
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.queryForObject("select moderation_status from messages where id = ?", String.class, UUID.fromString(messageId)))
                .isEqualTo("REJECTED");
    }

    @RepeatedTest(3)
    void rejectionWaitingBehindApprovalIsRejected() throws Exception {
        String username = unique("retbekle");
        TestClient owner = owner(username);
        TestClient anonymous = client();
        String id = submit(anonymous, username, "Ret bekleyen moderasyon");
        owner.postRequest("/api/conversations/" + id + "/replies", Map.of("content", "Cevap"));
        JsonNode followUp = anonymous.json(anonymous.postRequest("/api/conversations/" + id + "/replies", Map.of("content", "Takip mesajı")));
        String messageId = followUp.get("messages").get(2).get("id").asText();
        TestClient rejecter = ownerCopy(owner, username);

        ExecutorService pool = Executors.newSingleThreadExecutor();
        try (Connection blocker = lockConversationRow(id)) {
            Future<MvcResult> rejection = start(pool, () -> call(() -> {
                try {
                    return rejecter.postRequest("/api/owner/messages/" + messageId + "/reject", Map.of("expectedModerationRevision", 0));
                } catch (Exception ex) {
                    throw new IllegalStateException(ex);
                }
            }));
            awaitLockWaiter();
            try (PreparedStatement statement = blocker.prepareStatement(
                    "update messages set moderation_status = 'APPROVED', approved_at = now(), moderation_revision = moderation_revision + 1 where id = ?")) {
                statement.setObject(1, UUID.fromString(messageId));
                statement.executeUpdate();
            }
            blocker.commit();
            MvcResult result = rejection.get(TIMEOUT.toSeconds(), TimeUnit.SECONDS);
            assertThat(result.getResponse().getStatus()).isEqualTo(409);
            assertThat(rejecter.json(result).get("code").asText()).isEqualTo("MODERATION_STATE_CHANGED");
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.queryForObject("select moderation_status from messages where id = ?", String.class, UUID.fromString(messageId)))
                .isEqualTo("APPROVED");
    }

    @RepeatedTest(3)
    void concurrentBlockingOfSameSenderSucceedsAndStoresOneRow() throws Exception {
        String username = unique("engel");
        TestClient owner = owner(username);
        TestClient anonymous = client();
        String id = submit(anonymous, username, "Engellenecek gönderici");

        List<TestClient> clients = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            clients.add(ownerCopy(owner, username));
        }
        List<Callable<Integer>> tasks = new ArrayList<>();
        for (TestClient blocker : clients) {
            tasks.add(() -> blocker.postRequest("/api/owner/conversations/" + id + "/block-sender", Map.of()).getResponse().getStatus());
        }
        List<Integer> statuses = concurrently(tasks);
        assertThat(statuses).containsOnly(200);

        UUID profileId = jdbc.queryForObject("select profile_id from conversations where id = ?", UUID.class, UUID.fromString(id));
        UUID sessionId = jdbc.queryForObject("select anonymous_session_id from conversations where id = ?", UUID.class, UUID.fromString(id));
        assertThat(count("select count(*) from blocked_senders where profile_id = ? and anonymous_session_id = ?", profileId, sessionId))
                .isEqualTo(1);

        MvcResult repeated = owner.postRequest("/api/owner/conversations/" + id + "/block-sender", Map.of());
        assertThat(repeated.getResponse().getStatus()).isEqualTo(200);
        assertThat(owner.json(repeated).get("senderBlocked").asBoolean()).isTrue();

        MvcResult blockedReply = anonymous.postRequest("/api/public/profiles/" + username + "/conversations", Map.of(
                "content", "Engel sonrası yeni mesaj", "acknowledgedPublic", true));
        assertThat(blockedReply.getResponse().getStatus()).isEqualTo(403);
    }

    @Test
    void anonymousSenderCannotReplyToHiddenConversation() throws Exception {
        String username = unique("gizliyanit");
        TestClient owner = owner(username);
        TestClient anonymous = client();
        String id = submit(anonymous, username, "Gizlenecek soru");
        owner.postRequest("/api/conversations/" + id + "/replies", Map.of("content", "Sahibin cevabı"));
        assertThat(owner.postRequest("/api/owner/conversations/" + id + "/hide", Map.of()).getResponse().getStatus()).isEqualTo(200);

        JsonNode senderView = anonymous.json(anonymous.getRequest("/api/public/conversations/" + id));
        assertThat(senderView.get("viewer").get("canReply").asBoolean()).isFalse();

        int before = messageCount(id);
        MvcResult reply = anonymous.postRequest("/api/conversations/" + id + "/replies", Map.of("content", "Gizli konuşmaya yanıt"));
        assertThat(reply.getResponse().getStatus()).isEqualTo(409);
        assertThat(anonymous.json(reply).get("code").asText()).isEqualTo("CONVERSATION_HIDDEN");
        assertThat(messageCount(id)).isEqualTo(before);
        assertThat(status(id)).isEqualTo("HIDDEN");
        assertThat(client().getRequest("/api/public/conversations/" + id).getResponse().getStatus()).isEqualTo(404);

        MvcResult ownerReply = owner.postRequest("/api/conversations/" + id + "/replies", Map.of("content", "Sahip gizli konuşmayı yönetebilir"));
        assertThat(ownerReply.getResponse().getStatus()).isEqualTo(200);
        assertThat(status(id)).isEqualTo("HIDDEN");
    }

    @RepeatedTest(3)
    void independentConversationsCanBeModifiedConcurrently() throws Exception {
        String username = unique("bagimsiz");
        TestClient owner = owner(username);
        String first = submit(client(), username, "Birinci bağımsız konuşma");
        String second = submit(client(), username, "İkinci bağımsız konuşma");
        publish(owner, first);
        publish(owner, second);
        TestClient firstClient = ownerCopy(owner, username);
        TestClient secondClient = ownerCopy(owner, username);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try (Connection blocker = lockConversationRow(first)) {
            Future<Integer> blocked = start(pool, () -> statusOf(() -> {
                try {
                    return firstClient.postRequest("/api/conversations/" + first + "/replies", Map.of("content", "Kilitli konuşmaya yanıt"));
                } catch (Exception ex) {
                    throw new IllegalStateException(ex);
                }
            }));
            awaitLockWaiter();

            Future<Integer> independent = start(pool, () -> statusOf(() -> {
                try {
                    return secondClient.postRequest("/api/owner/conversations/" + second + "/hide", Map.of());
                } catch (Exception ex) {
                    throw new IllegalStateException(ex);
                }
            }));
            assertThat(independent.get(10, TimeUnit.SECONDS)).isEqualTo(200);
            assertThat(blocked.isDone()).isFalse();
            assertThat(status(second)).isEqualTo("HIDDEN");
            blocker.commit();
            assertThat(blocked.get(TIMEOUT.toSeconds(), TimeUnit.SECONDS)).isEqualTo(200);
        } finally {
            pool.shutdownNow();
        }
    }

    @RepeatedTest(2)
    void concurrentAnonymousRepliesDoNotDuplicateNotifications() throws Exception {
        String username = unique("bildirim");
        TestClient owner = owner(username);
        TestClient anonymous = client();
        String id = submit(anonymous, username, "Bildirim sorusu");
        owner.postRequest("/api/conversations/" + id + "/replies", Map.of("content", "Bildirim cevabı"));

        List<TestClient> clients = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            clients.add(copy(anonymous));
        }
        List<Callable<Integer>> tasks = new ArrayList<>();
        for (int i = 0; i < clients.size(); i++) {
            TestClient sender = clients.get(i);
            int index = i;
            tasks.add(() -> sender.postRequest("/api/conversations/" + id + "/replies",
                    Map.of("content", "Anonim takip " + index)).getResponse().getStatus());
        }
        List<Integer> statuses = concurrently(tasks);
        long successes = statuses.stream().filter(status -> status == 200).count();
        assertThat(successes).isEqualTo(1);
        assertThat(statuses).allMatch(status -> status == 200 || status == 409);
        assertThat(count("select count(*) from notifications where conversation_id = ? and type = 'ANONYMOUS_REPLY'",
                UUID.fromString(id))).isEqualTo(1);
        assertThat(messageCount(id)).isEqualTo(3);
    }

    @RepeatedTest(2)
    void concurrentAccountDeletionAndReplyDoNotRestoreDeletedAccountData() throws Exception {
        String username = unique("hesap");
        TestClient owner = owner(username);
        String id = submit(client(), username, "Hesap silme sorusu");
        publish(owner, id);
        TestClient replyClient = ownerCopy(owner, username);
        TestClient deletionClient = ownerCopy(owner, username);

        List<Integer> statuses = concurrently(List.of(
                () -> replyClient.postRequest("/api/conversations/" + id + "/replies", Map.of("content", "Silme sırasında yanıt"))
                        .getResponse().getStatus(),
                () -> deletionClient.perform(MockMvcRequestBuilders
                                .delete("/api/auth/account"), Map.of("confirmation", username))
                        .getResponse().getStatus()));

        assertThat(statuses.get(1)).isEqualTo(204);
        assertThat(count("select count(*) from conversations where id = ?", UUID.fromString(id))).isZero();
        assertThat(count("select count(*) from profiles where username = ?", username)).isZero();
        assertThat(client().getRequest("/api/public/conversations/" + id).getResponse().getStatus()).isEqualTo(404);
        assertThat(statuses.get(0)).isIn(200, 404);
    }
}
