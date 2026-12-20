package codes.fsk.ask.anonymous;

import codes.fsk.ask.common.CryptoUtils;
import codes.fsk.ask.config.AppProperties;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AnonymousSessionService {

    public static final String COOKIE_NAME = "ask_anon";

    private final AnonymousSessionRepository repository;
    private final AppProperties properties;

    public AnonymousSessionService(AnonymousSessionRepository repository, AppProperties properties) {
        this.repository = repository;
        this.properties = properties;
    }

    @Transactional
    public Optional<AnonymousSession> resolve(HttpServletRequest request) {
        String token = readCookie(request);
        if (token == null || token.length() < 32 || token.length() > 128) {
            return Optional.empty();
        }
        Instant now = Instant.now();
        return repository.findByTokenHash(CryptoUtils.sha256(token))
                .filter(session -> !session.isExpired(now));
    }

    @Transactional
    public AnonymousSession resolveOrCreate(HttpServletRequest request, HttpServletResponse response) {
        Optional<AnonymousSession> existing = resolve(request);
        Instant now = Instant.now();
        if (existing.isPresent()) {
            AnonymousSession session = existing.get();
            session.refresh(now, nextExpiry(session, now));
            return session;
        }
        String token = CryptoUtils.randomToken(32);
        Instant expiry = now.plus(properties.anonymousSession().ttl());
        AnonymousSession session = repository.save(new AnonymousSession(CryptoUtils.sha256(token), expiry));
        writeCookie(response, token, properties.anonymousSession().ttl());
        return session;
    }

    @Transactional
    public void refreshCookieIfPresent(HttpServletRequest request, HttpServletResponse response) {
        String token = readCookie(request);
        resolve(request).ifPresent(session -> {
            Instant now = Instant.now();
            Instant expiry = nextExpiry(session, now);
            session.refresh(now, expiry);
            Duration remaining = Duration.between(now, expiry);
            writeCookie(response, token, remaining.isNegative() ? Duration.ZERO : remaining);
        });
    }

    private Instant nextExpiry(AnonymousSession session, Instant now) {
        Instant sliding = now.plus(properties.anonymousSession().ttl());
        Instant absolute = session.getCreatedAt().plus(properties.anonymousSession().maxLifetime());
        return sliding.isBefore(absolute) ? sliding : absolute;
    }

    private String readCookie(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (COOKIE_NAME.equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }

    private void writeCookie(HttpServletResponse response, String token, Duration maxAge) {
        ResponseCookie cookie = ResponseCookie.from(COOKIE_NAME, token)
                .httpOnly(true)
                .secure(properties.cookieSecure())
                .sameSite("Lax")
                .path("/")
                .maxAge(maxAge)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }

    public void clearCookie(HttpServletResponse response) {
        ResponseCookie cookie = ResponseCookie.from(COOKIE_NAME, "")
                .httpOnly(true)
                .secure(properties.cookieSecure())
                .sameSite("Lax")
                .path("/")
                .maxAge(Duration.ZERO)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }
}
