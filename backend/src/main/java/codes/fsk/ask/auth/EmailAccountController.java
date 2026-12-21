package codes.fsk.ask.auth;

import codes.fsk.ask.auth.AuthDtos.EmailRequest;
import codes.fsk.ask.auth.AuthDtos.PasswordResetRequest;
import codes.fsk.ask.auth.AuthDtos.TokenRequest;
import codes.fsk.ask.auth.AuthDtos.VerificationConfirmRequest;
import codes.fsk.ask.auth.EmailAccountService.TokenStatus;
import codes.fsk.ask.common.ApiException;
import codes.fsk.ask.mail.EmailOutboxService;
import codes.fsk.ask.mail.OutboxCipher;
import codes.fsk.ask.security.RateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.context.SecurityContextHolder;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@Slf4j
public class EmailAccountController {

    private static final String EMAIL_PATTERN = "^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$";

    private final EmailAccountService accounts;
    private final RateLimiter rateLimiter;
    private final EmailOutboxService outbox;
    private final OutboxCipher cipher;
    private final JdbcTemplate jdbc;
    private final AuthService authService;

    @PostMapping("/api/auth/email-verification/resend")
    public ResponseEntity<Map<String, String>> resend(@RequestBody(required = false) EmailRequest request,
                                                      HttpServletRequest httpRequest) {
        String email = normalize(request == null ? null : request.email());
        String ipKey = rateLimiter.clientKey(httpRequest);
        return noStore(accounts.resendVerification(email, ipKey));
    }

    @PostMapping("/api/auth/email-verification/status")
    public ResponseEntity<TokenStatus> verificationStatus(@RequestBody(required = false) TokenRequest request) {
        String token = request == null ? null : request.token();
        return noStore(accounts.verificationStatus(token));
    }

    @PostMapping("/api/auth/email-verification/confirm")
    public ResponseEntity<Map<String, Object>> confirm(@RequestBody(required = false) VerificationConfirmRequest request,
                                                       HttpServletRequest httpRequest,
                                                       HttpServletResponse response) {
        String token = request == null ? null : request.token();
        String username = request == null ? null : request.username();
        String password = request == null ? null : request.password();
        String confirmation = request == null ? null : request.passwordConfirmation();
        EmailAccountService.CreatedAccount created = accounts.confirmVerification(token, username, password, confirmation);

        Map<String, Object> result = new LinkedHashMap<>();
        try {
            Map<String, Object> session = authService.loginVerifiedAccount(created.userId(), httpRequest, response);
            result.putAll(session);
            result.put("loginRequired", false);
            result.put("message", "Hesabın oluşturuldu.");
        } catch (RuntimeException ex) {
            SecurityContextHolder.clearContext();
            HttpSession session = httpRequest.getSession(false);
            if (session != null) {
                session.invalidate();
            }
            log.warn("Hesap oluşturuldu ancak otomatik giriş tamamlanamadı: {}", ex.getClass().getSimpleName());
            result.put("authenticated", false);
            result.put("onboarded", false);
            result.put("loginRequired", true);
            result.put("message", "Hesabın oluşturuldu. Devam etmek için giriş yap.");
        }
        return noStore(result);
    }

    @PostMapping("/api/auth/password-reset/request")
    public ResponseEntity<Map<String, String>> requestReset(@RequestBody(required = false) EmailRequest request,
                                                            HttpServletRequest httpRequest) {
        String email = normalize(request == null ? null : request.email());
        String ipKey = rateLimiter.clientKey(httpRequest);
        return noStore(accounts.requestPasswordReset(email, ipKey));
    }

    @PostMapping("/api/auth/password-reset/status")
    public ResponseEntity<TokenStatus> resetStatus(@RequestBody(required = false) TokenRequest request) {
        String token = request == null ? null : request.token();
        return noStore(accounts.resetStatus(token));
    }

    @PostMapping("/api/auth/password-reset/confirm")
    public ResponseEntity<Map<String, String>> reset(@RequestBody(required = false) PasswordResetRequest request) {
        String token = request == null ? null : request.token();
        String password = request == null ? null : request.password();
        String confirmation = request == null ? null : request.passwordConfirmation();
        accounts.resetPassword(token, password, confirmation);
        return noStore(Map.of("message", "Şifren güncellendi. Yeni şifrenle giriş yapabilirsin."));
    }

    @GetMapping("/api/dev/mail")
    public ResponseEntity<List<Map<String, Object>>> capturedMail(@RequestParam(required = false) String email) {
        if (!outbox.localCaptureEnabled()) {
            throw ApiException.notFound("İstenen kaynak bulunamadı.");
        }
        List<Map<String, Object>> messages = jdbc.query("""
                select purpose, recipient, subject, text_content, created_at
                from email_outbox
                where status = 'CAPTURED'
                order by created_at desc
                limit 50
                """, (rs, row) -> {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("purpose", rs.getString("purpose"));
            item.put("recipient", cipher.decrypt(rs.getString("recipient")));
            item.put("subject", cipher.decrypt(rs.getString("subject")));
            item.put("text", cipher.decrypt(rs.getString("text_content")));
            item.put("createdAt", rs.getTimestamp("created_at").toInstant().toString());
            return item;
        });
        if (email != null && !email.isBlank()) {
            String wanted = email.trim().toLowerCase(Locale.ROOT);
            List<Map<String, Object>> filtered = new ArrayList<>();
            for (Map<String, Object> message : messages) {
                String recipient = String.valueOf(message.get("recipient")).toLowerCase(Locale.ROOT);
                if (recipient.equals(wanted)) {
                    filtered.add(message);
                }
            }
            messages = filtered;
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(messages);
    }

    private String normalize(String value) {
        String email = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        boolean invalid = !email.matches(EMAIL_PATTERN) || email.length() > 200;
        if (invalid) {
            throw new ApiException(org.springframework.http.HttpStatus.BAD_REQUEST, "VALIDATION_ERROR",
                    "Geçerli bir e-posta adresi gir.", Map.of("email", "Geçerli bir e-posta adresi gir."));
        }
        return email;
    }

    private <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header("Referrer-Policy", "no-referrer")
                .body(body);
    }
}
