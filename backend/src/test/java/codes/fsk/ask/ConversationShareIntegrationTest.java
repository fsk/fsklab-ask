package codes.fsk.ask;

import codes.fsk.ask.support.PostgresIntegrationTest;
import codes.fsk.ask.support.TestClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;

class ConversationShareIntegrationTest extends PostgresIntegrationTest {

    private static final AtomicInteger SEQ = new AtomicInteger();
    private static final String UNAVAILABLE = "Bu konuşma artık paylaşıma uygun değil.";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired JdbcTemplate jdbc;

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

    private String answered(TestClient owner, TestClient anonymous, String username, String question, String answer) throws Exception {
        String id = submit(anonymous, username, question);
        MvcResult reply = owner.postRequest("/api/conversations/" + id + "/replies", Map.of("content", answer));
        assertThat(reply.getResponse().getStatus()).as(reply.getResponse().getContentAsString()).isEqualTo(200);
        return id;
    }

    private String previewPath(String id) {
        return "/api/owner/conversations/" + id + "/share-preview";
    }

    @Test
    void ownerReceivesOnlyPublicQuestionAnswerAndCanonicalUrls() throws Exception {
        String username = unique("paylas");
        TestClient owner = owner(username);
        TestClient anonymous = client();
        String question = "Yazılımcı olmasaydın ne olmak isterdin?";
        String answer = "Herhalde saat ustası olurdum. 😄";
        String id = answered(owner, anonymous, username, question, answer);

        MvcResult followUp = anonymous.postRequest("/api/conversations/" + id + "/replies", Map.of("content", "Gizli takip mesajı"));
        assertThat(followUp.getResponse().getStatus()).isEqualTo(200);

        MvcResult result = owner.getRequest(previewPath(id));
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getResponse().getHeader("Cache-Control")).contains("no-store");
        JsonNode body = owner.json(result);
        assertThat(body.get("username").asText()).isEqualTo(username);
        assertThat(body.get("question").asText()).isEqualTo(question);
        assertThat(body.get("answer").asText()).isEqualTo(answer);
        assertThat(body.get("profileUrl").asText()).isEqualTo("http://localhost:5174/" + username);
        assertThat(body.get("conversationUrl").asText()).isEqualTo("http://localhost:5174/" + username + "/c/" + id);
        assertThat(body.get("contentVersion").asText()).isNotBlank();
        assertThat(body.fieldNames()).toIterable().containsExactlyInAnyOrder(
                "username", "displayName", "avatarUrl", "profileUrl", "conversationUrl", "question", "answer", "contentVersion");

        String payload = body.toString();
        assertThat(payload).doesNotContain("Gizli takip mesajı");
        assertThat(payload).doesNotContain(username + "@example.com");
        assertThat(payload).doesNotContain("anonymousSession");
        assertThat(payload).doesNotContain("moderation");
        String sessionId = jdbc.queryForObject(
                "select anonymous_session_id::text from conversations where id = ?::uuid", String.class, id);
        if (sessionId != null) {
            assertThat(payload).doesNotContain(sessionId);
        }
        String profileId = jdbc.queryForObject("select profile_id::text from conversations where id = ?::uuid", String.class, id);
        assertThat(payload).doesNotContain(profileId);
    }

    @Test
    void pendingAndUnansweredConversationsCannotBeShared() throws Exception {
        String username = unique("bekleyen");
        TestClient owner = owner(username);
        String id = submit(client(), username, "Henüz cevaplanmamış soru");

        MvcResult result = owner.getRequest(previewPath(id));
        assertThat(result.getResponse().getStatus()).isEqualTo(409);
        JsonNode body = owner.json(result);
        assertThat(body.get("code").asText()).isEqualTo("SHARE_UNAVAILABLE");
        assertThat(body.get("message").asText()).isEqualTo(UNAVAILABLE);
        assertThat(body.toString()).doesNotContain("Henüz cevaplanmamış soru");
    }

    @Test
    void hiddenAndDeletedConversationsBecomeUnavailableAfterSharingWasAllowed() throws Exception {
        String username = unique("gizli");
        TestClient owner = owner(username);
        TestClient anonymous = client();
        String hiddenId = answered(owner, anonymous, username, "Gizlenecek soru", "Gizlenecek cevap");
        String deletedId = answered(owner, anonymous, username, "Silinecek soru", "Silinecek cevap");

        assertThat(owner.getRequest(previewPath(hiddenId)).getResponse().getStatus()).isEqualTo(200);
        assertThat(owner.getRequest(previewPath(deletedId)).getResponse().getStatus()).isEqualTo(200);

        assertThat(owner.postRequest("/api/owner/conversations/" + hiddenId + "/hide", Map.of()).getResponse().getStatus()).isEqualTo(200);
        assertThat(owner.deleteRequest("/api/owner/conversations/" + deletedId).getResponse().getStatus()).isIn(200, 204);

        for (String id : new String[] { hiddenId, deletedId }) {
            MvcResult result = owner.getRequest(previewPath(id));
            assertThat(result.getResponse().getStatus()).isEqualTo(409);
            assertThat(owner.json(result).get("message").asText()).isEqualTo(UNAVAILABLE);
        }
    }

    @Test
    void rejectedOwnerAnswerIsNotIncluded() throws Exception {
        String username = unique("reddedilen");
        TestClient owner = owner(username);
        String id = answered(owner, client(), username, "Soru metni", "Reddedilecek cevap");
        jdbc.update("update messages set moderation_status = 'REJECTED' where conversation_id = ?::uuid and sender_type = 'OWNER'", id);

        MvcResult result = owner.getRequest(previewPath(id));
        assertThat(result.getResponse().getStatus()).isEqualTo(409);
        assertThat(result.getResponse().getContentAsString()).doesNotContain("Reddedilecek cevap");
    }

    @Test
    void otherUsersAndAnonymousVisitorsCannotReadSharePreview() throws Exception {
        String username = unique("sahip");
        TestClient owner = owner(username);
        String id = answered(owner, client(), username, "Özel olmayan soru", "Cevap");

        TestClient other = owner(unique("baska"));
        MvcResult otherResult = other.getRequest(previewPath(id));
        assertThat(otherResult.getResponse().getStatus()).isEqualTo(404);
        assertThat(otherResult.getResponse().getContentAsString()).doesNotContain("Özel olmayan soru");

        MvcResult anonymousResult = client().getRequest(previewPath(id));
        assertThat(anonymousResult.getResponse().getStatus()).isIn(401, 403);

        MvcResult missing = owner.getRequest(previewPath(UUID.randomUUID().toString()));
        assertThat(missing.getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    void contentVersionChangesWhenPublishedContentChanges() throws Exception {
        String username = unique("surum");
        TestClient owner = owner(username);
        String id = answered(owner, client(), username, "İlk soru", "İlk cevap");
        String before = owner.json(owner.getRequest(previewPath(id))).get("contentVersion").asText();

        jdbc.update("update messages set content = ? where conversation_id = ?::uuid and sender_type = 'OWNER'", "Güncel cevap", id);
        JsonNode after = owner.json(owner.getRequest(previewPath(id)));
        assertThat(after.get("answer").asText()).isEqualTo("Güncel cevap");
        assertThat(after.get("contentVersion").asText()).isNotEqualTo(before);
    }
}
