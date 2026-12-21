package codes.fsk.ask.security;

import codes.fsk.ask.common.ApiException;
import codes.fsk.ask.config.AppProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Service
@RequiredArgsConstructor
@Slf4j
public class CaptchaService {

    private static final URI VERIFY_URI = URI.create("https://challenges.cloudflare.com/turnstile/v0/siteverify");

    private final AppProperties properties;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    public boolean required(boolean suspicious) {
        AppProperties.Captcha captcha = properties.captcha();
        if (!captcha.usable()) {
            return false;
        }
        return captcha.alwaysRequired() || suspicious;
    }

    public void verifyIfRequired(String token, boolean suspicious) {
        if (!required(suspicious)) {
            return;
        }
        if (token == null || token.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "CAPTCHA_REQUIRED",
                    "Devam etmek için güvenlik doğrulamasını tamamla.");
        }
        if (!verify(token)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "CAPTCHA_FAILED",
                    "Güvenlik doğrulaması başarısız oldu. Lütfen tekrar dene.");
        }
    }

    private boolean verify(String token) {
        try {
            String secretKey = properties.captcha().secretKey();
            String encodedSecret = URLEncoder.encode(secretKey, StandardCharsets.UTF_8);
            String encodedToken = URLEncoder.encode(token, StandardCharsets.UTF_8);
            String body = "secret=" + encodedSecret + "&response=" + encodedToken;
            HttpRequest.BodyPublisher requestBody = HttpRequest.BodyPublishers.ofString(body);
            HttpRequest request = HttpRequest.newBuilder(VERIFY_URI)
                    .timeout(Duration.ofSeconds(8))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(requestBody)
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            ObjectMapper objectMapper = new ObjectMapper();
            JsonNode json = objectMapper.readTree(response.body());
            return json.path("success").asBoolean(false);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception e) {
            log.warn("CAPTCHA doğrulama servisine ulaşılamadı: {}", e.getClass().getSimpleName());
            return false;
        }
    }
}
