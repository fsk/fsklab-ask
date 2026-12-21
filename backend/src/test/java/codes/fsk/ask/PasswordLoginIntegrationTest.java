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
                "email", email.toUpperCase(), "username", username()));
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(201);
        JsonNode registration = user.json(result);
        assertThat(registration.get("verificationRequired").asBoolean()).isTrue();
        assertThat(registration.get("email").asText()).isEqualTo(email);

        JsonNode pending = user.json(user.getRequest("/api/auth/me"));
        assertThat(pending.get("authenticated").asBoolean()).isFalse();

        EmailTestSupport.verify(user, jdbc, email, "guclu-sifre-123");
        TestClient returning = client();
        MvcResult login = returning.postRequest("/api/auth/login", Map.of("email", email, "password", "guclu-sifre-123"));
        assertThat(login.getResponse().getStatus()).isEqualTo(200);
        JsonNode me = returning.json(login);
        assertThat(me.get("authenticated").asBoolean()).isTrue();
        assertThat(me.get("user").get("email").asText()).isEqualTo(email);
        assertThat(me.get("onboarded").asBoolean()).isTrue();
        user = returning;

        String hash = jdbc.queryForObject("select password_hash from users where lower(email) = ?", String.class, email);
        assertThat(hash).startsWith("$2");
        assertThat(hash).doesNotContain("guclu-sifre-123");

        JsonNode current = user.json(user.getRequest("/api/auth/me"));
        assertThat(current.get("authenticated").asBoolean()).isTrue();

        assertThat(jdbc.queryForObject("""
                select count(*) from profiles p join users u on u.id = p.user_id where lower(u.email) = ?
                """, Integer.class, email)).isEqualTo(1);
    }

    private String username() {
        return "u" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    }

    @Test
    void loginAcceptsCorrectPasswordAndRejectsWrongPassword() throws Exception {
        String email = email();
        TestClient registered = client();
        assertThat(registered.postRequest("/api/auth/register", Map.of("email", email, "username", username()))
                .getResponse().getStatus()).isEqualTo(201);
        EmailTestSupport.verify(registered, jdbc, email, "dogru-sifre-1");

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
    void loginAcceptsUsernameOrEmail() throws Exception {
        String email = email();
        String username = username();
        TestClient registered = client();
        assertThat(registered.postRequest("/api/auth/register", Map.of("email", email, "username", username))
                .getResponse().getStatus()).isEqualTo(201);
        EmailTestSupport.verify(registered, jdbc, email, "dogru-sifre-1");

        for (String identifier : new String[] {username, username.toUpperCase(), "@" + username, email, email.toUpperCase()}) {
            TestClient login = client();
            MvcResult success = login.postRequest("/api/auth/login", Map.of("email", identifier, "password", "dogru-sifre-1"));
            assertThat(success.getResponse().getStatus()).as(identifier + ": " + success.getResponse().getContentAsString()).isEqualTo(200);
            assertThat(login.json(success).get("authenticated").asBoolean()).isTrue();
            assertThat(login.json(success).get("user").get("email").asText()).isEqualTo(email);
            assertThat(login.json(success).get("profile").get("username").asText()).isEqualTo(username);
        }

        TestClient wrongPassword = client();
        MvcResult wrong = wrongPassword.postRequest("/api/auth/login", Map.of("email", username, "password", "yanlis-sifre"));
        assertThat(wrong.getResponse().getStatus()).isEqualTo(401);
        assertThat(wrongPassword.json(wrong).get("message").asText()).isEqualTo("E-posta, kullanıcı adı veya şifre hatalı.");
        assertThat(wrongPassword.json(wrongPassword.getRequest("/api/auth/me")).get("authenticated").asBoolean()).isFalse();

        MvcResult unknown = client().postRequest("/api/auth/login", Map.of("email", username() + "x", "password", "dogru-sifre-1"));
        assertThat(unknown.getResponse().getStatus()).isEqualTo(401);
        assertThat(client().json(unknown).get("message").asText()).isEqualTo("E-posta, kullanıcı adı veya şifre hatalı.");
    }

    @Test
    void duplicateEmailAndInvalidUsernameAreRejected() throws Exception {
        String email = email();
        TestClient user = client();
        assertThat(user.postRequest("/api/auth/register", Map.of("email", email, "username", username()))
                .getResponse().getStatus()).isEqualTo(201);
        EmailTestSupport.verify(user, jdbc, email, "uzun-sifre-1");

        MvcResult duplicate = client().postRequest("/api/auth/register", Map.of("email", email.toUpperCase(), "username", username()));
        assertThat(duplicate.getResponse().getStatus()).isEqualTo(409);
        assertThat(client().json(duplicate).get("code").asText()).isEqualTo("EMAIL_TAKEN");

        MvcResult invalidUsername = client().postRequest("/api/auth/register", Map.of("email", email(), "username", "bad-name"));
        assertThat(invalidUsername.getResponse().getStatus()).isEqualTo(400);
        assertThat(client().json(invalidUsername).get("code").asText()).isEqualTo("INVALID_USERNAME");

        MvcResult invalidEmail = client().postRequest("/api/auth/register", Map.of("email", "gecersiz", "username", username()));
        assertThat(invalidEmail.getResponse().getStatus()).isEqualTo(400);

        String fresh = email();
        TestClient pending = client();
        assertThat(pending.postRequest("/api/auth/register", Map.of("email", fresh, "username", username()))
                .getResponse().getStatus()).isEqualTo(201);
        String token = EmailTestSupport.latestToken(pending, fresh, "EMAIL_VERIFICATION");
        MvcResult weak = pending.postRequest("/api/auth/email-verification/confirm", Map.of(
                "token", token, "password", "kisa", "passwordConfirmation", "kisa"));
        assertThat(weak.getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void registrationCannotTakeOverExistingAccountWithoutPassword() throws Exception {
        String email = email();
        client().login(email, "Eski Hesap");

        MvcResult result = client().postRequest("/api/auth/register", Map.of("email", email, "username", username()));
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
