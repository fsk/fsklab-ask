package codes.fsk.ask.mail;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

@Component
@Slf4j
public class BrevoEmailSender implements EmailSender {

    private final MailProperties properties;
    private final ObjectMapper objectMapper;
    private final RestClient client;

    public BrevoEmailSender(MailProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        Duration connectTimeout = properties.connectTimeout() == null ? Duration.ofSeconds(5) : properties.connectTimeout();
        Duration readTimeout = properties.readTimeout() == null ? Duration.ofSeconds(10) : properties.readTimeout();
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(connectTimeout)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(readTimeout);
        this.client = RestClient.builder().requestFactory(requestFactory).build();
    }

    @Override
    public EmailDeliveryResult send(EmailMessage message) {
        if (!properties.enabled()) {
            return new EmailDeliveryResult(EmailDeliveryResult.Outcome.DISABLED, "MAIL_DISABLED");
        }
        if (!properties.configured()) {
            return new EmailDeliveryResult(EmailDeliveryResult.Outcome.REJECTED, "MAIL_NOT_CONFIGURED");
        }
        Map<String, Object> sender = new LinkedHashMap<>();
        sender.put("name", properties.fromName());
        sender.put("email", properties.fromAddress());

        Map<String, Object> recipient = new LinkedHashMap<>();
        recipient.put("email", message.recipient());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sender", sender);
        body.put("to", List.of(recipient));
        body.put("subject", message.subject());
        body.put("htmlContent", message.htmlContent());
        body.put("textContent", message.textContent());

        try {
            client.post()
                    .uri(properties.apiUrl())
                    .header("api-key", properties.apiKey())
                    .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                    .header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
            return new EmailDeliveryResult(EmailDeliveryResult.Outcome.SENT, null);
        } catch (RestClientResponseException ex) {
            int status = ex.getStatusCode().value();
            String responseBody = ex.getResponseBodyAsString(StandardCharsets.UTF_8);
            EmailDeliveryResult.Outcome outcome = classify(status, responseBody);
            log.warn("E-posta sağlayıcısı isteği reddetti: durum={}, sonuç={}", status, outcome);
            return new EmailDeliveryResult(outcome, "HTTP_" + status);
        } catch (ResourceAccessException ex) {
            EmailDeliveryResult.Outcome outcome = connectionFailure(ex) ? EmailDeliveryResult.Outcome.CONNECTION_FAILED
                    : EmailDeliveryResult.Outcome.TIMEOUT;
            log.warn("E-posta sağlayıcısına ulaşılamadı: sonuç={}", outcome);
            return new EmailDeliveryResult(outcome, outcome.name());
        } catch (RuntimeException ex) {
            log.warn("E-posta gönderimi tamamlanamadı: hata={}", ex.getClass().getSimpleName());
            return new EmailDeliveryResult(EmailDeliveryResult.Outcome.TIMEOUT, "UNEXPECTED");
        }
    }

    private EmailDeliveryResult.Outcome classify(int status, String responseBody) {
        if (quotaExhausted(responseBody)) {
            return EmailDeliveryResult.Outcome.QUOTA_EXHAUSTED;
        }
        if (status == 429) {
            return EmailDeliveryResult.Outcome.RATE_LIMITED;
        }
        if (status >= 500) {
            return EmailDeliveryResult.Outcome.SERVER_ERROR;
        }
        return EmailDeliveryResult.Outcome.REJECTED;
    }

    private boolean quotaExhausted(String responseBody) {
        if (responseBody == null || responseBody.isBlank()) {
            return false;
        }
        try {
            JsonNode json = objectMapper.readTree(responseBody);
            String code = json.path("code").asText("").toLowerCase(Locale.ROOT);
            String message = json.path("message").asText("").toLowerCase(Locale.ROOT);
            boolean quotaCode = code.contains("quota") || code.contains("not_enough_credits") || code.contains("credit");
            boolean quotaMessage = message.contains("quota") || message.contains("credit") || message.contains("limit exceeded");
            return quotaCode || quotaMessage;
        } catch (Exception ex) {
            return false;
        }
    }

    private boolean connectionFailure(Throwable error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof ConnectException || current instanceof UnknownHostException) {
                return true;
            }
            if (current instanceof SocketTimeoutException) {
                String message = current.getMessage();
                boolean connectTimeout = message != null && message.toLowerCase(Locale.ROOT).contains("connect");
                if (connectTimeout) {
                    return true;
                }
            }
            current = current.getCause();
        }
        return false;
    }
}
