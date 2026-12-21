package codes.fsk.ask;

import java.sql.Timestamp;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import codes.fsk.ask.anonymous.AnonymousSessionRepository;
import codes.fsk.ask.common.CryptoUtils;
import codes.fsk.ask.support.PostgresIntegrationTest;
import codes.fsk.ask.support.TestClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

class ConversationFlowIntegrationTest extends PostgresIntegrationTest {

    private static final AtomicInteger SEQ = new AtomicInteger();

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired AnonymousSessionRepository anonymousSessions;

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

    private String submit(TestClient anonymous, String username, String content) throws Exception {
        MvcResult result = anonymous.postRequest("/api/public/profiles/" + username + "/conversations", Map.of(
                "category", "SORU", "content", content, "acknowledgedPublic", true));
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(201);
        return anonymous.json(result).get("conversationId").asText();
    }

    private void setVisibility(TestClient owner, String mode) throws Exception {
        MvcResult result = owner.putRequest("/api/owner/settings", Map.of("visibilityMode", mode));
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void profileCreationStoresProfileWithManualApprovalDefault() throws Exception {
        String username = unique("profil");
        TestClient owner = owner(username);

        JsonNode me = owner.json(owner.getRequest("/api/auth/me"));
        assertThat(me.get("authenticated").asBoolean()).isTrue();
        assertThat(me.get("onboarded").asBoolean()).isTrue();
        assertThat(me.get("profile").get("username").asText()).isEqualTo(username);
        assertThat(me.get("profile").get("visibilityMode").asText()).isEqualTo("MANUAL_APPROVAL");

        JsonNode profile = owner.json(client().getRequest("/api/public/profiles/" + username.toUpperCase()));
        assertThat(profile.get("username").asText()).isEqualTo(username);
        assertThat(profile.get("displayName").asText()).isEqualTo("Kullanıcı " + username);
    }

    @Test
    void duplicateUsernameIsRejectedCaseInsensitivelyAndReservedNamesAreBlocked() throws Exception {
        String username = unique("Tekrar");
        owner(username);

        TestClient other = client();
        other.login(unique("diger") + "@example.com", "Diğer");
        MvcResult duplicate = other.postRequest("/api/auth/onboarding", Map.of(
                "username", username.toLowerCase(), "displayName", "Başka Kişi"));
        assertThat(duplicate.getResponse().getStatus()).isEqualTo(409);
        assertThat(other.json(duplicate).get("code").asText()).isEqualTo("USERNAME_TAKEN");

        MvcResult reserved = other.postRequest("/api/auth/onboarding", Map.of("username", "panel", "displayName", "Başka Kişi"));
        assertThat(reserved.getResponse().getStatus()).isEqualTo(400);

        MvcResult invalid = other.postRequest("/api/auth/onboarding", Map.of("username", "kötü ad!", "displayName", "Başka Kişi"));
        assertThat(invalid.getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void anonymousMessageSubmissionRequiresAcknowledgementAndCreatesHttpOnlySession() throws Exception {
        String username = unique("anon");
        owner(username);
        TestClient anonymous = client();

        MvcResult missingAck = anonymous.postRequest("/api/public/profiles/" + username + "/conversations",
                Map.of("category", "SORU", "content", "Merhaba"));
        assertThat(missingAck.getResponse().getStatus()).isEqualTo(400);
        assertThat(anonymous.json(missingAck).get("code").asText()).isEqualTo("ACKNOWLEDGEMENT_REQUIRED");

        MvcResult result = anonymous.postRequest("/api/public/profiles/" + username + "/conversations", Map.of(
                "category", "ITIRAF", "content", "Seni çok takdir ediyorum.", "acknowledgedPublic", true));
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        assertThat(anonymous.json(result).get("status").asText()).isEqualTo("PENDING");

        Cookie cookie = anonymous.cookie("ask_anon");
        assertThat(cookie).isNotNull();
        assertThat(cookie.isHttpOnly()).isTrue();
        assertThat(cookie.getValue()).hasSizeGreaterThanOrEqualTo(40);

        Integer stored = jdbc.queryForObject(
                "select count(*) from anonymous_sessions where token_hash = ?", Integer.class, CryptoUtils.sha256(cookie.getValue()));
        assertThat(stored).isEqualTo(1);
        Integer raw = jdbc.queryForObject(
                "select count(*) from anonymous_sessions where token_hash = ?", Integer.class, cookie.getValue());
        assertThat(raw).isZero();

        JsonNode feed = anonymous.json(anonymous.getRequest("/api/public/profiles/" + username + "/conversations"));
        assertThat(feed.get("items")).isEmpty();
    }

    @Test
    void ownerReplyPublishesConversationAndOriginalSenderCanReply() throws Exception {
        String username = unique("yanit");
        TestClient owner = owner(username);
        TestClient anonymous = client();
        String id = submit(anonymous, username, "Yazılımcı olmasaydın ne olurdun?");

        MvcResult reply = owner.postRequest("/api/conversations/" + id + "/replies", Map.of("content", "Muhtemelen pilot olurdum."));
        assertThat(reply.getResponse().getStatus()).isEqualTo(200);
        JsonNode replied = owner.json(reply);
        assertThat(replied.get("status").asText()).isEqualTo("PUBLISHED");
        assertThat(replied.get("answered").asBoolean()).isTrue();
        assertThat(replied.get("messages")).hasSize(2);

        MvcResult followUp = anonymous.postRequest("/api/conversations/" + id + "/replies", Map.of("content", "Neden pilot?"));
        assertThat(followUp.getResponse().getStatus()).isEqualTo(200);
        JsonNode view = anonymous.json(followUp);
        assertThat(view.get("viewer").get("role").asText()).isEqualTo("ANONYMOUS_SENDER");
        assertThat(view.get("messages")).hasSize(3);
        assertThat(view.get("messages").get(2).get("moderationStatus").asText()).isEqualTo("PENDING");

        JsonNode publicView = client().json(client().getRequest("/api/public/conversations/" + id));
        assertThat(publicView.get("messages")).hasSize(2);
        assertThat(publicView.toString()).doesNotContain("Neden pilot?");
        assertThat(publicView.toString()).doesNotContain("anonymousSession");
    }

    @Test
    void followUpReplyRequiresModerationBeforeItBecomesPublic() throws Exception {
        String username = unique("moderasyon");
        TestClient owner = owner(username);
        TestClient anonymous = client();
        String id = submit(anonymous, username, "En sevdiğin şehir?");
        owner.postRequest("/api/conversations/" + id + "/replies", Map.of("content", "İzmir."));
        JsonNode followUp = anonymous.json(anonymous.postRequest("/api/conversations/" + id + "/replies", Map.of("content", "Neden İzmir?")));
        String messageId = followUp.get("messages").get(2).get("id").asText();

        JsonNode before = client().json(client().getRequest("/api/public/conversations/" + id));
        assertThat(before.get("messages")).hasSize(2);

        MvcResult approve = owner.postRequest("/api/owner/messages/" + messageId + "/approve", Map.of("expectedModerationRevision", 0));
        assertThat(approve.getResponse().getStatus()).isEqualTo(200);

        JsonNode after = client().json(client().getRequest("/api/public/conversations/" + id));
        assertThat(after.get("messages")).hasSize(3);
        assertThat(after.get("messages").get(2).get("content").asText()).isEqualTo("Neden İzmir?");
    }

    @Test
    void messageApprovalPublishesPendingConversation() throws Exception {
        String username = unique("onay");
        TestClient owner = owner(username);
        String id = submit(client(), username, "Onaylanacak mesaj");

        assertThat(client().getRequest("/api/public/conversations/" + id).getResponse().getStatus()).isEqualTo(404);

        MvcResult approve = owner.postRequest("/api/owner/conversations/" + id + "/approve", Map.of());
        assertThat(approve.getResponse().getStatus()).isEqualTo(200);
        assertThat(owner.json(approve).get("status").asText()).isEqualTo("PUBLISHED");

        MvcResult visible = client().getRequest("/api/public/conversations/" + id);
        assertThat(visible.getResponse().getStatus()).isEqualTo(200);
        JsonNode feed = client().json(client().getRequest("/api/public/profiles/" + username + "/conversations"));
        assertThat(feed.get("items")).hasSize(1);
    }

    @Test
    void thirdPartyCannotReply() throws Exception {
        String username = unique("ucuncu");
        TestClient owner = owner(username);
        TestClient anonymous = client();
        String id = submit(anonymous, username, "Soru?");
        owner.postRequest("/api/conversations/" + id + "/replies", Map.of("content", "Cevap."));

        TestClient stranger = client();
        submit(stranger, username, "Başka bir konuşma");
        MvcResult attempt = stranger.postRequest("/api/conversations/" + id + "/replies", Map.of("content", "Araya gireyim"));
        assertThat(attempt.getResponse().getStatus()).isEqualTo(403);

        MvcResult noSession = client().postRequest("/api/conversations/" + id + "/replies", Map.of("content", "Oturumsuz"));
        assertThat(noSession.getResponse().getStatus()).isEqualTo(403);

        TestClient otherOwner = owner(unique("baskasahip"));
        MvcResult otherOwnerAttempt = otherOwner.postRequest("/api/conversations/" + id + "/replies", Map.of("content", "Başka sahip"));
        assertThat(otherOwnerAttempt.getResponse().getStatus()).isEqualTo(403);
    }

    @Test
    void hiddenConversationIsNotAccessibleToVisitors() throws Exception {
        String username = unique("gizli");
        TestClient owner = owner(username);
        setVisibility(owner, "AUTOMATIC_PUBLICATION");
        String id = submit(client(), username, "Gizlenecek mesaj");
        assertThat(client().getRequest("/api/public/conversations/" + id).getResponse().getStatus()).isEqualTo(200);

        MvcResult hide = owner.postRequest("/api/owner/conversations/" + id + "/hide", Map.of());
        assertThat(hide.getResponse().getStatus()).isEqualTo(200);

        assertThat(client().getRequest("/api/public/conversations/" + id).getResponse().getStatus()).isEqualTo(404);
        JsonNode feed = client().json(client().getRequest("/api/public/profiles/" + username + "/conversations"));
        assertThat(feed.get("items")).isEmpty();
        assertThat(client().getRequest("/api/og/conversations/" + id + ".png").getResponse().getStatus()).isEqualTo(404);

        MvcResult ownerView = owner.getRequest("/api/public/conversations/" + id);
        assertThat(ownerView.getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void closedConversationRejectsFurtherReplies() throws Exception {
        String username = unique("kapali");
        TestClient owner = owner(username);
        TestClient anonymous = client();
        String id = submit(anonymous, username, "Kapanacak soru");
        owner.postRequest("/api/conversations/" + id + "/replies", Map.of("content", "Cevap"));

        MvcResult end = anonymous.postRequest("/api/conversations/" + id + "/end", Map.of());
        assertThat(end.getResponse().getStatus()).isEqualTo(200);
        assertThat(anonymous.json(end).get("closed").asBoolean()).isTrue();

        MvcResult ownerReply = owner.postRequest("/api/conversations/" + id + "/replies", Map.of("content", "Yeni cevap"));
        assertThat(ownerReply.getResponse().getStatus()).isEqualTo(409);
        assertThat(owner.json(ownerReply).get("code").asText()).isEqualTo("CONVERSATION_CLOSED");

        MvcResult anonymousReply = anonymous.postRequest("/api/conversations/" + id + "/replies", Map.of("content", "Yeni soru"));
        assertThat(anonymousReply.getResponse().getStatus()).isEqualTo(409);
    }

    @Test
    void blockedAnonymousSenderCannotSendMessages() throws Exception {
        String username = unique("engel");
        TestClient owner = owner(username);
        TestClient anonymous = client();
        String id = submit(anonymous, username, "İlk mesaj");

        MvcResult block = owner.postRequest("/api/owner/conversations/" + id + "/block-sender", Map.of());
        assertThat(block.getResponse().getStatus()).isEqualTo(200);
        assertThat(owner.json(block).get("senderBlocked").asBoolean()).isTrue();

        MvcResult blocked = anonymous.postRequest("/api/public/profiles/" + username + "/conversations", Map.of(
                "category", "SORU", "content", "Tekrar yazıyorum", "acknowledgedPublic", true));
        assertThat(blocked.getResponse().getStatus()).isEqualTo(403);
        assertThat(anonymous.json(blocked).get("code").asText()).isEqualTo("SENDER_BLOCKED");

        owner.postRequest("/api/conversations/" + id + "/replies", Map.of("content", "Cevap"));
        MvcResult blockedReply = anonymous.postRequest("/api/conversations/" + id + "/replies", Map.of("content", "Yanıt"));
        assertThat(blockedReply.getResponse().getStatus()).isEqualTo(403);

        TestClient differentSender = client();
        MvcResult allowed = differentSender.postRequest("/api/public/profiles/" + username + "/conversations", Map.of(
                "category", "SORU", "content", "Farklı gönderici", "acknowledgedPublic", true));
        assertThat(allowed.getResponse().getStatus()).isEqualTo(201);
    }

    @Test
    void rateLimitingRejectsExcessiveAnonymousMessages() throws Exception {
        String username = unique("limit");
        owner(username);
        TestClient anonymous = client();
        int limited = 0;
        for (int i = 0; i < 24; i++) {
            MvcResult result = anonymous.postRequest("/api/public/profiles/" + username + "/conversations", Map.of(
                    "category", "DIGER", "content", "Mesaj numarası " + i, "acknowledgedPublic", true));
            if (result.getResponse().getStatus() == 429) {
                limited++;
                assertThat(anonymous.json(result).get("code").asText()).isEqualTo("RATE_LIMITED");
            } else {
                assertThat(result.getResponse().getStatus()).isEqualTo(201);
            }
        }
        assertThat(limited).isGreaterThan(0);
    }

    @Test
    void expiredAnonymousSessionLosesAccessToItsConversations() throws Exception {
        String username = unique("sure");
        TestClient owner = owner(username);
        TestClient anonymous = client();
        String id = submit(anonymous, username, "Süresi dolacak");
        owner.postRequest("/api/conversations/" + id + "/replies", Map.of("content", "Cevap"));

        JsonNode inbox = anonymous.json(anonymous.getRequest("/api/anonymous/conversations"));
        assertThat(inbox.get("items")).hasSize(1);

        Cookie cookie = anonymous.cookie("ask_anon");
        jdbc.update("update anonymous_sessions set expires_at = ? where token_hash = ?",
                Timestamp.from(Instant.now().minusSeconds(60)), CryptoUtils.sha256(cookie.getValue()));

        JsonNode expiredInbox = anonymous.json(anonymous.getRequest("/api/anonymous/conversations"));
        assertThat(expiredInbox.get("items")).isEmpty();

        JsonNode detail = anonymous.json(anonymous.getRequest("/api/public/conversations/" + id));
        assertThat(detail.get("viewer").get("role").asText()).isEqualTo("VISITOR");

        MvcResult reply = anonymous.postRequest("/api/conversations/" + id + "/replies", Map.of("content", "Hâlâ ben"));
        assertThat(reply.getResponse().getStatus()).isEqualTo(403);
        assertThat(anonymousSessions.findByTokenHash(CryptoUtils.sha256(cookie.getValue()))).isPresent();
    }

    @Test
    void answeredOnlyVisibilityKeepsUnansweredMessagesPrivate() throws Exception {
        String username = unique("cevapli");
        TestClient owner = owner(username);
        setVisibility(owner, "ANSWERED_ONLY");
        String id = submit(client(), username, "Cevap bekleyen soru");

        assertThat(client().getRequest("/api/public/conversations/" + id).getResponse().getStatus()).isEqualTo(404);
        owner.postRequest("/api/conversations/" + id + "/replies", Map.of("content", "Cevap verdim"));
        assertThat(client().getRequest("/api/public/conversations/" + id).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void disabledAnonymousMessagesRejectSubmissions() throws Exception {
        String username = unique("kapali_profil");
        TestClient owner = owner(username);
        owner.putRequest("/api/owner/settings", Map.of("anonymousMessagesEnabled", false));
        MvcResult result = client().postRequest("/api/public/profiles/" + username + "/conversations", Map.of(
                "category", "SORU", "content", "Merhaba", "acknowledgedPublic", true));
        assertThat(result.getResponse().getStatus()).isEqualTo(403);
        assertThat(client().json(result).get("code").asText()).isEqualTo("MESSAGES_DISABLED");
    }

    @Test
    void requestsWithoutCsrfTokenAreRejected() throws Exception {
        MvcResult result = mvc.perform(MockMvcRequestBuilders
                        .post("/api/public/profiles/herhangi/conversations")
                        .contentType("application/json")
                        .content("{\"content\":\"x\",\"acknowledgedPublic\":true}"))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(403);
    }

    @Test
    void adminEndpointsRequireAdminRole() throws Exception {
        assertThat(client().getRequest("/api/admin/metrics").getResponse().getStatus()).isEqualTo(401);
        TestClient user = owner(unique("normal"));
        assertThat(user.getRequest("/api/admin/metrics").getResponse().getStatus()).isEqualTo(403);
    }

    @Test
    void deletedConversationDisappears() throws Exception {
        String username = unique("sil");
        TestClient owner = owner(username);
        setVisibility(owner, "AUTOMATIC_PUBLICATION");
        String id = submit(client(), username, "Silinecek");
        assertThat(owner.deleteRequest("/api/owner/conversations/" + id).getResponse().getStatus()).isEqualTo(204);
        assertThat(client().getRequest("/api/public/conversations/" + UUID.fromString(id)).getResponse().getStatus()).isEqualTo(404);
        assertThat(owner.json(owner.getRequest("/api/owner/conversations")).get("items")).isEmpty();
    }

    @Test
    void cursorPaginationReturnsDistinctPages() throws Exception {
        String username = unique("sayfa");
        TestClient owner = owner(username);
        setVisibility(owner, "AUTOMATIC_PUBLICATION");
        for (int i = 0; i < 5; i++) {
            submit(client(), username, "Sayfalama mesajı " + i);
        }
        JsonNode first = client().json(client().getRequest("/api/public/profiles/" + username + "/conversations?limit=2"));
        assertThat(first.get("items")).hasSize(2);
        assertThat(first.get("hasMore").asBoolean()).isTrue();
        String cursor = first.get("nextCursor").asText();
        JsonNode second = client().json(client().getRequest("/api/public/profiles/" + username + "/conversations?limit=2&cursor=" + cursor));
        assertThat(second.get("items")).hasSize(2);
        assertThat(second.get("items").get(0).get("id").asText()).isNotEqualTo(first.get("items").get(0).get("id").asText());
        assertThat(second.get("items").get(0).get("id").asText()).isNotEqualTo(first.get("items").get(1).get("id").asText());
    }

    @Test
    void openGraphMetadataIsGeneratedForProfiles() throws Exception {
        String username = unique("og");
        owner(username);
        MvcResult page = client().getRequest("/" + username);
        assertThat(page.getResponse().getStatus()).isEqualTo(200);
        String html = page.getResponse().getContentAsString();
        assertThat(html).contains("og:title");
        assertThat(html).contains("@" + username);
        assertThat(html).contains("/api/og/profiles/" + username + ".png");

        MvcResult image = client().getRequest("/api/og/profiles/" + username + ".png");
        assertThat(image.getResponse().getStatus()).isEqualTo(200);
        assertThat(image.getResponse().getContentType()).isEqualTo("image/png");
    }

    @Test
    void reportsCanBeSubmitted() throws Exception {
        String username = unique("rapor");
        TestClient owner = owner(username);
        setVisibility(owner, "AUTOMATIC_PUBLICATION");
        String id = submit(client(), username, "Bildirilecek içerik");
        MvcResult report = client().postRequest("/api/public/reports", Map.of("conversationId", id, "reason", "SPAM", "details", "Spam"));
        assertThat(report.getResponse().getStatus()).isEqualTo(201);
        status().isCreated();
    }
}
