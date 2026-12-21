package codes.fsk.ask;

import static org.assertj.core.api.Assertions.assertThat;

import codes.fsk.ask.support.TestClient;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;

final class EmailTestSupport {

    private static final Pattern LINK = Pattern.compile("#token=([A-Za-z0-9_-]+)");

    private EmailTestSupport() {}

    static String latestToken(TestClient client, String email, String purpose) throws Exception {
        MvcResult result = client.getRequest("/api/dev/mail?email=" + email);
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        JsonNode messages = client.json(result);
        for (JsonNode message : messages) {
            if (!purpose.equals(message.get("purpose").asText())) {
                continue;
            }
            Matcher matcher = LINK.matcher(message.get("text").asText());
            if (matcher.find()) {
                return matcher.group(1);
            }
        }
        throw new AssertionError("Yerel e-posta bulunamadı: " + purpose);
    }

    static List<String> links(TestClient client, String email, String purpose) throws Exception {
        MvcResult result = client.getRequest("/api/dev/mail?email=" + email);
        JsonNode messages = client.json(result);
        List<String> tokens = new ArrayList<>();
        for (JsonNode message : messages) {
            if (purpose.equals(message.get("purpose").asText())) {
                Matcher matcher = LINK.matcher(message.get("text").asText());
                if (matcher.find()) {
                    tokens.add(matcher.group(1));
                }
            }
        }
        return tokens;
    }

    static void verify(TestClient client, JdbcTemplate jdbc, String email, String password) throws Exception {
        String token = latestToken(client, email, "EMAIL_VERIFICATION");
        MvcResult result = client.postRequest("/api/auth/email-verification/confirm", Map.of(
                "token", token,
                "password", password,
                "passwordConfirmation", password));
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(200);
    }
}
