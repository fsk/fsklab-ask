package codes.fsk.ask.auth;

import codes.fsk.ask.auth.AuthDtos.DeleteAccountRequest;
import codes.fsk.ask.auth.AuthDtos.DevLoginRequest;
import codes.fsk.ask.auth.AuthDtos.LoginRequest;
import codes.fsk.ask.auth.AuthDtos.RegisterRequest;
import codes.fsk.ask.common.ApiException;
import codes.fsk.ask.common.CryptoUtils;
import codes.fsk.ask.config.AppProperties;
import codes.fsk.ask.mail.EmailOutboxService;
import codes.fsk.ask.profile.Profile;
import codes.fsk.ask.profile.ProfileRepository;
import codes.fsk.ask.profile.ProfileService;
import codes.fsk.ask.profile.ProfileService.OwnerProfile;
import codes.fsk.ask.security.RateLimiter;
import codes.fsk.ask.user.UserAccount;
import codes.fsk.ask.user.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AuthService {

    private static final String EMAIL_PATTERN = "^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$";

    private final CurrentUser currentUser;
    private final UserRepository users;
    private final ProfileRepository profiles;
    private final ProfileService profileService;
    private final AccountService accounts;
    private final AppProperties properties;
    private final RateLimiter rateLimiter;
    private final EmailAccountService emailAccounts;
    private final EmailOutboxService outbox;
    private final SecurityContextRepository contextRepository = new HttpSessionSecurityContextRepository();

    public Map<String, Object> config() {
        boolean captchaUsable = properties.captcha().usable();
        String siteKey = captchaUsable ? properties.captcha().siteKey() : null;
        boolean captchaAlwaysRequired = captchaUsable && properties.captcha().alwaysRequired();

        Map<String, Object> captcha = new LinkedHashMap<>();
        captcha.put("enabled", captchaUsable);
        captcha.put("provider", "turnstile");
        captcha.put("siteKey", siteKey);
        captcha.put("alwaysRequired", captchaAlwaysRequired);

        Map<String, Object> result = new LinkedHashMap<>();
        boolean devLoginEnabled = devLoginAvailable();
        result.put("localMailCaptureEnabled", localMailCapture());
        String publicBaseUrl = properties.baseUrl();
        int messageMaxLength = properties.limits().messageMaxLength();
        result.put("devLoginEnabled", devLoginEnabled);
        result.put("captcha", captcha);
        result.put("publicBaseUrl", publicBaseUrl);
        result.put("messageMaxLength", messageMaxLength);
        return result;
    }

    public Map<String, String> csrf(CsrfToken token) {
        return Map.of("headerName", token.getHeaderName(), "token", token.getToken());
    }

    public Map<String, Object> me() {
        Map<String, Object> result = new LinkedHashMap<>();
        Optional<AppUserPrincipal> principal = currentUser.principal();
        if (principal.isEmpty()) {
            return anonymousSessionView(result);
        }
        UUID userId = principal.get().getUserId();
        UserAccount user = users.findById(userId).orElse(null);
        boolean missingOrDeleted = user == null || user.isDeleted();
        if (missingOrDeleted) {
            return anonymousSessionView(result);
        }
        accounts.recordActivity(userId);
        boolean onboarded = profiles.existsByUserId(userId);
        Map<String, Object> userView = new LinkedHashMap<>();
        userView.put("name", user.getName());
        userView.put("email", user.getEmail());
        userView.put("pictureUrl", user.getPictureUrl());

        OwnerProfile profile = onboarded ? profileService.ownerProfile(userId) : null;
        result.put("authenticated", true);
        result.put("onboarded", onboarded);
        result.put("isAdmin", user.isAdmin());
        result.put("user", userView);
        result.put("profile", profile);
        return result;
    }

    private Map<String, Object> anonymousSessionView(Map<String, Object> result) {
        result.put("authenticated", false);
        result.put("onboarded", false);
        result.put("isAdmin", false);
        result.put("user", null);
        result.put("profile", null);
        return result;
    }

    public Map<String, Object> devLogin(DevLoginRequest request, HttpServletRequest httpRequest,
                                        HttpServletResponse response) {
        if (!devLoginAvailable()) {
            throw ApiException.notFound("İstenen kaynak bulunamadı.");
        }
        String clientKey = rateLimiter.clientKey(httpRequest);
        int authPerIpPerHour = properties.rateLimit().authPerIpPerHour();
        rateLimiter.check("auth-ip", clientKey, authPerIpPerHour, Duration.ofHours(1));
        boolean emailMissing = request.email() == null;
        String email = emailMissing ? "" : request.email().trim().toLowerCase(Locale.ROOT);
        boolean invalidEmail = !email.matches(EMAIL_PATTERN) || email.length() > 200;
        if (invalidEmail) {
            throw ApiException.badRequest("VALIDATION_ERROR", "Geçerli bir e-posta adresi gir.");
        }
        boolean nameMissing = request.name() == null || request.name().isBlank();
        String name = nameMissing ? email.substring(0, email.indexOf('@')) : request.name().trim();
        UserAccount user = accounts.upsertFromIdentity("dev:" + email, email, name, null);
        return establishSession(user, httpRequest, response);
    }

    public Map<String, Object> register(RegisterRequest request, HttpServletRequest httpRequest,
                                        HttpServletResponse response) {
        String clientKey = rateLimiter.clientKey(httpRequest);
        int authPerIpPerHour = properties.rateLimit().authPerIpPerHour();
        rateLimiter.check("auth-ip", clientKey, authPerIpPerHour, Duration.ofHours(1));
        String requestedEmail = request == null ? null : request.email();
        String email = normalizeEmail(requestedEmail);
        String username = request == null ? null : request.username();
        String clientKeyForMail = rateLimiter.clientKey(httpRequest);
        return emailAccounts.register(email, username, clientKeyForMail);
    }

    public Map<String, Object> login(LoginRequest request, HttpServletRequest httpRequest,
                                     HttpServletResponse response) {
        String clientKey = rateLimiter.clientKey(httpRequest);
        int authPerIpPerHour = properties.rateLimit().authPerIpPerHour();
        rateLimiter.check("auth-ip", clientKey, authPerIpPerHour, Duration.ofHours(1));
        boolean identifierMissing = request == null || request.email() == null;
        String identifier = identifierMissing ? "" : request.email().trim().toLowerCase(Locale.ROOT);
        boolean passwordMissing = request == null || request.password() == null;
        String password = passwordMissing ? "" : request.password();
        boolean credentialsInvalid = identifier.isEmpty()
                || password.isEmpty()
                || password.getBytes(StandardCharsets.UTF_8).length > 72;
        if (credentialsInvalid) {
            throw ApiException.unauthorized("E-posta, kullanıcı adı veya şifre hatalı.");
        }
        String hmacSecret = properties.hmacSecret();
        String loginKey = CryptoUtils.hmacSha256(hmacSecret, "login:" + identifier);
        rateLimiter.check("login-email", loginKey, 10, Duration.ofMinutes(15));
        accounts.findByLoginIdentifier(identifier).ifPresent(account -> {
            String accountKey = CryptoUtils.hmacSha256(hmacSecret, "login-account:" + account.getId());
            rateLimiter.check("login-account", accountKey, 10, Duration.ofMinutes(15));
        });
        UserAccount user = accounts.authenticate(identifier, password);
        if (!user.isEmailVerified()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "EMAIL_NOT_VERIFIED",
                    "Giriş yapmadan önce e-posta adresini doğrulamalısın.");
        }
        return establishSession(user, httpRequest, response);
    }

    public Map<String, Object> loginVerifiedAccount(UUID userId, HttpServletRequest httpRequest,
                                                    HttpServletResponse response) {
        UserAccount user = users.findById(userId)
                .filter(account -> !account.isDeleted() && account.isEmailVerified())
                .orElseThrow(() -> ApiException.unauthorized("Oturum oluşturulamadı."));
        return establishSession(user, httpRequest, response);
    }

    private Map<String, Object> establishSession(UserAccount user, HttpServletRequest httpRequest,
                                                 HttpServletResponse response) {
        accounts.recordActivity(user.getId());
        boolean nameMissing = user.getName() == null;
        String name = nameMissing ? user.getId().toString() : user.getName();
        AppUserPrincipal principal = AppUserPrincipal.of(user.getId(), user.isAdmin(), name, user.getSessionVersion());
        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);

        httpRequest.getSession(true);
        httpRequest.changeSessionId();
        contextRepository.saveContext(context, httpRequest, response);
        return me();
    }

    public void deleteAccount(DeleteAccountRequest request, HttpServletRequest httpRequest) {
        UUID userId = currentUser.requireUserId();
        Optional<Profile> profile = profiles.findByUserId(userId);
        String expected = profile.map(Profile::getUsername).orElse("SİL");
        boolean confirmationMissing = request == null || request.confirmation() == null;
        String confirmation = confirmationMissing ? "" : request.confirmation().trim();
        boolean confirmationMatches = confirmation.equalsIgnoreCase(expected);
        if (!confirmationMatches) {
            throw ApiException.badRequest("CONFIRMATION_REQUIRED",
                    "Hesabı silmek için kullanıcı adını doğru yazmalısın.");
        }
        accounts.deleteAccount(userId);
        profileService.cleanupAfterAccountDeletion(userId);
        HttpSession session = httpRequest.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        SecurityContextHolder.clearContext();
    }

    private String normalizeEmail(String value) {
        boolean emailMissing = value == null;
        String email = emailMissing ? "" : value.trim().toLowerCase(Locale.ROOT);
        boolean invalidEmail = !email.matches(EMAIL_PATTERN) || email.length() > 200;
        if (invalidEmail) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Geçerli bir e-posta adresi gir.",
                    Map.of("email", "Geçerli bir e-posta adresi gir."));
        }
        return email;
    }

    private boolean localMailCapture() {
        return outbox.localCaptureEnabled();
    }

    private boolean devLoginAvailable() {
        return properties.auth().devLoginEnabled() && !properties.production();
    }
}
