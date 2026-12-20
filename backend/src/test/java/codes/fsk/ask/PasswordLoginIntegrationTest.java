package codes.fsk.ask;

import static org.assertj.core.api.Assertions.assertThat;

import codes.fsk.ask.support.PostgresIntegrationTest;
import codes.fsk.ask.support.TestClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

class PasswordLoginIntegrationTest extends PostgresIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired JdbcTemplate jdbc;

    private TestClient client() {
        return new TestClient(mvc, mapper);
    }

    private String email() {
        return "hesap-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
    }

    @Test
    void registrationCreatesSessionAndStoresPasswordHash() throws Exception {
        TestClient user = client();
        String email = email();

        MvcResult result = user.postRequest("/api/auth/register", Map.of(
                "email", email.toUpperCase(), "password", "guclu-sifre-123", "name", "Yeni Kullanıcı"));
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(201);
        JsonNode me = user.json(result);
        assertThat(me.get("authenticated").asBoolean()).isTrue();
        assertThat(me.get("user").get("email").asText()).isEqualTo(email);
        assertThat(me.get("onboarded").asBoolean()).isFalse();

        String hash = jdbc.queryForObject("select password_hash from users where lower(email) = ?", String.class, email);
        assertThat(hash).startsWith("$2");
        assertThat(hash).doesNotContain("guclu-sifre-123");

        JsonNode current = user.json(user.getRequest("/api/auth/me"));
        assertThat(current.get("authenticated").asBoolean()).isTrue();

        MvcResult onboarding = user.postRequest("/api/auth/onboarding", Map.of(
                "username", "u" + UUID.randomUUID().toString().replace("-", "").substring(0, 10),
                "displayName", "Yeni Kullanıcı"));
        assertThat(onboarding.getResponse().getStatus()).isEqualTo(201);
    }

    @Test
    void loginAcceptsCorrectPasswordAndRejectsWrongPassword() throws Exception {
        String email = email();
        TestClient registered = client();
        assertThat(registered.postRequest("/api/auth/register", Map.of("email", email, "password", "dogru-sifre-1", "name", "Kişi"))
                .getResponse().getStatus()).isEqualTo(201);

        TestClient login = client();
        MvcResult wrong = login.postRequest("/api/auth/login", Map.of("email", email, "password", "yanlis-sifre"));
        assertThat(wrong.getResponse().getStatus()).isEqualTo(401);
        assertThat(login.json(login.getRequest("/api/auth/me")).get("authenticated").asBoolean()).isFalse();

        MvcResult success = login.postRequest("/api/auth/login", Map.of("email", email.toUpperCase(), "password", "dogru-sifre-1"));
        assertThat(success.getResponse().getStatus()).isEqualTo(200);
        assertThat(login.json(success).get("authenticated").asBoolean()).isTrue();
        assertThat(login.json(login.getRequest("/api/auth/me")).get("user").get("email").asText()).isEqualTo(email);
    }

    @Test
    void duplicateEmailAndWeakPasswordAreRejected() throws Exception {
        String email = email();
        TestClient user = client();
        assertThat(user.postRequest("/api/auth/register", Map.of("email", email, "password", "uzun-sifre-1"))
                .getResponse().getStatus()).isEqualTo(201);

        MvcResult duplicate = client().postRequest("/api/auth/register", Map.of("email", email.toUpperCase(), "password", "baska-sifre-1"));
        assertThat(duplicate.getResponse().getStatus()).isEqualTo(409);
        assertThat(client().json(duplicate).get("code").asText()).isEqualTo("EMAIL_TAKEN");

        MvcResult weak = client().postRequest("/api/auth/register", Map.of("email", email(), "password", "kisa"));
        assertThat(weak.getResponse().getStatus()).isEqualTo(400);

        MvcResult invalidEmail = client().postRequest("/api/auth/register", Map.of("email", "gecersiz", "password", "uzun-sifre-1"));
        assertThat(invalidEmail.getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void registrationCannotTakeOverExistingAccountWithoutPassword() throws Exception {
        String email = email();
        client().login(email, "Eski Hesap");

        MvcResult result = client().postRequest("/api/auth/register", Map.of("email", email, "password", "yeni-sifre-123"));
        assertThat(result.getResponse().getStatus()).isEqualTo(409);

        MvcResult login = client().postRequest("/api/auth/login", Map.of("email", email, "password", "yeni-sifre-123"));
        assertThat(login.getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void googleLoginEndpointsAndConfigurationAreRemoved() throws Exception {
        TestClient visitor = client();
        JsonNode config = visitor.json(visitor.getRequest("/api/config"));
        assertThat(config.has("googleLoginEnabled")).isFalse();
        assertThat(config.has("googleLoginUrl")).isFalse();

        MvcResult oauth = visitor.getRequest("/oauth2/authorization/google");
        assertThat(oauth.getResponse().getStatus()).isNotEqualTo(302);

        MvcResult avatar = visitor.postRequest("/api/owner/profile/google-avatar", Map.of());
        assertThat(avatar.getResponse().getStatus()).isIn(401, 403, 404, 405);
    }
}
