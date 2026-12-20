package codes.fsk.ask.auth;

import codes.fsk.ask.common.ApiException;
import codes.fsk.ask.config.AppProperties;
import codes.fsk.ask.profile.ProfileRepository;
import codes.fsk.ask.profile.ProfileService;
import codes.fsk.ask.profile.ProfileService.OwnerProfile;
import codes.fsk.ask.user.UserAccount;
import codes.fsk.ask.user.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.constraints.NotBlank;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AuthController {

    private final CurrentUser currentUser;
    private final UserRepository users;
    private final ProfileRepository profiles;
    private final ProfileService profileService;
    private final AccountService accounts;
    private final AppProperties properties;
    private final codes.fsk.ask.security.RateLimiter rateLimiter;
    private final SecurityContextRepository contextRepository = new HttpSessionSecurityContextRepository();

    public AuthController(CurrentUser currentUser, UserRepository users, ProfileRepository profiles,
                          ProfileService profileService, AccountService accounts, AppProperties properties,
                          codes.fsk.ask.security.RateLimiter rateLimiter) {
        this.currentUser = currentUser;
        this.users = users;
        this.profiles = profiles;
        this.profileService = profileService;
        this.accounts = accounts;
        this.properties = properties;
        this.rateLimiter = rateLimiter;
    }

    public record DevLoginRequest(@NotBlank String email, String name) {}

    public record RegisterRequest(String email, String password, String name) {}

    public record LoginRequest(String email, String password) {}

    public record DeleteAccountRequest(String confirmation) {}

    @GetMapping("/api/config")
    public Map<String, Object> config() {
        Map<String, Object> captcha = new LinkedHashMap<>();
        captcha.put("enabled", properties.captcha().usable());
        captcha.put("provider", "turnstile");
        captcha.put("siteKey", properties.captcha().usable() ? properties.captcha().siteKey() : null);
        captcha.put("alwaysRequired", properties.captcha().usable() && properties.captcha().alwaysRequired());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("devLoginEnabled", devLoginAvailable());
        result.put("captcha", captcha);
        result.put("publicBaseUrl", properties.baseUrl());
        result.put("messageMaxLength", properties.limits().messageMaxLength());
        return result;
    }

    @GetMapping("/api/auth/csrf")
    public Map<String, String> csrf(CsrfToken token) {
        return Map.of("headerName", token.getHeaderName(), "token", token.getToken());
    }

    @GetMapping("/api/auth/me")
    public Map<String, Object> me() {
        Map<String, Object> result = new LinkedHashMap<>();
        var principal = currentUser.principal();
        if (principal.isEmpty()) {
            result.put("authenticated", false);
            result.put("onboarded", false);
            result.put("isAdmin", false);
            result.put("user", null);
            result.put("profile", null);
            return result;
        }
        UUID userId = principal.get().getUserId();
        UserAccount user = users.findById(userId).orElse(null);
        if (user == null || user.isDeleted()) {
            result.put("authenticated", false);
            result.put("onboarded", false);
            result.put("isAdmin", false);
            result.put("user", null);
            result.put("profile", null);
            return result;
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

    @PostMapping("/api/auth/dev-login")
    public Map<String, Object> devLogin(@RequestBody DevLoginRequest request,
                                        HttpServletRequest httpRequest, HttpServletResponse response) {
        if (!devLoginAvailable()) {
            throw ApiException.notFound("İstenen kaynak bulunamadı.");
        }
        rateLimiter.check("auth-ip", rateLimiter.clientKey(httpRequest), properties.rateLimit().authPerIpPerHour(), Duration.ofHours(1));
        String email = request.email() == null ? "" : request.email().trim().toLowerCase(Locale.ROOT);
        if (!email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$") || email.length() > 200) {
            throw ApiException.badRequest("VALIDATION_ERROR", "Geçerli bir e-posta adresi gir.");
        }
        String name = request.name() == null || request.name().isBlank() ? email.substring(0, email.indexOf('@')) : request.name().trim();
        UserAccount user = accounts.upsertFromIdentity("dev:" + email, email, name, null);
        return establishSession(user, httpRequest, response);
    }

    @PostMapping("/api/auth/register")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> register(@RequestBody RegisterRequest request,
                                        HttpServletRequest httpRequest, HttpServletResponse response) {
        rateLimiter.check("auth-ip", rateLimiter.clientKey(httpRequest), properties.rateLimit().authPerIpPerHour(), Duration.ofHours(1));
        String email = normalizeEmail(request == null ? null : request.email());
        String password = request == null || request.password() == null ? "" : request.password();
        validatePassword(password);
        String name = request.name() == null || request.name().isBlank()
                ? email.substring(0, email.indexOf('@'))
                : request.name().trim();
        if (name.length() > 80) {
            throw ApiException.badRequest("VALIDATION_ERROR", "Ad en fazla 80 karakter olabilir.");
        }
        UserAccount user = accounts.register(email, password, name);
        return establishSession(user, httpRequest, response);
    }

    @PostMapping("/api/auth/login")
    public Map<String, Object> login(@RequestBody LoginRequest request,
                                     HttpServletRequest httpRequest, HttpServletResponse response) {
        rateLimiter.check("auth-ip", rateLimiter.clientKey(httpRequest), properties.rateLimit().authPerIpPerHour(), Duration.ofHours(1));
        String email = request == null || request.email() == null ? "" : request.email().trim().toLowerCase(Locale.ROOT);
        String password = request == null || request.password() == null ? "" : request.password();
        if (email.isEmpty() || password.isEmpty() || password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72) {
            throw ApiException.unauthorized("E-posta veya şifre hatalı.");
        }
        rateLimiter.check("login-email", codes.fsk.ask.common.CryptoUtils.hmacSha256(properties.hmacSecret(), "login:" + email), 10, Duration.ofMinutes(15));
        UserAccount user = accounts.authenticate(email, password);
        return establishSession(user, httpRequest, response);
    }

    private Map<String, Object> establishSession(UserAccount user, HttpServletRequest httpRequest, HttpServletResponse response) {
        accounts.recordActivity(user.getId());
        String name = user.getName() == null ? user.getId().toString() : user.getName();
        AppUserPrincipal principal = AppUserPrincipal.of(user.getId(), user.isAdmin(), name);
        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);

        HttpSession existing = httpRequest.getSession(false);
        if (existing != null) {
            httpRequest.changeSessionId();
        }
        contextRepository.saveContext(context, httpRequest, response);
        return me();
    }

    @DeleteMapping("/api/auth/account")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteAccount(@RequestBody(required = false) DeleteAccountRequest request,
                              HttpServletRequest httpRequest) {
        UUID userId = currentUser.requireUserId();
        String expected = profiles.findByUserId(userId).map(p -> p.getUsername()).orElse("SİL");
        String confirmation = request == null || request.confirmation() == null ? "" : request.confirmation().trim();
        if (!confirmation.equalsIgnoreCase(expected)) {
            throw ApiException.badRequest("CONFIRMATION_REQUIRED",
                    "Hesabı silmek için kullanıcı adını doğru yazmalısın.");
        }
        profileService.deleteUploadedAvatar(userId);
        accounts.deleteAccount(userId);
        HttpSession session = httpRequest.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        SecurityContextHolder.clearContext();
    }

    private String normalizeEmail(String value) {
        String email = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
        if (!email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$") || email.length() > 200) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Geçerli bir e-posta adresi gir.",
                    Map.of("email", "Geçerli bir e-posta adresi gir."));
        }
        return email;
    }

    private void validatePassword(String password) {
        int bytes = password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        if (password.length() < 8 || bytes > 72) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Şifre en az 8 karakter olmalı ve 72 baytı aşmamalı.",
                    Map.of("password", "Şifre en az 8 karakter olmalı ve 72 baytı aşmamalı."));
        }
    }

    private boolean devLoginAvailable() {
        return properties.auth().devLoginEnabled() && !properties.production();
    }
}
