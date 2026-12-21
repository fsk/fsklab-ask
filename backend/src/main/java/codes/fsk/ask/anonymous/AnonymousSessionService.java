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
import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class AnonymousSessionService {

    public static final String COOKIE_NAME = "ask_anon";

    private final AnonymousSessionRepository repository;
    private final AppProperties properties;

    @Transactional
    public Optional<AnonymousSession> resolve(HttpServletRequest request) {
        String token = readCookie(request);
        boolean invalidToken = token == null || token.length() < 32 || token.length() > 128;
        if (invalidToken) {
            return Optional.empty();
        }
        Instant now = Instant.now();
        String tokenHash = CryptoUtils.sha256(token);
        return repository.findByTokenHash(tokenHash)
                .filter(session -> !session.isExpired(now));
    }

    @Transactional
    public AnonymousSession resolveOrCreate(HttpServletRequest request, HttpServletResponse response) {
        Optional<AnonymousSession> existing = resolve(request);
        Instant now = Instant.now();
        if (existing.isPresent()) {
            AnonymousSession session = existing.get();
            Instant expiry = nextExpiry(session, now);
            session.refresh(now, expiry);
            return session;
        }
        String token = CryptoUtils.randomToken(32);
        Duration ttl = properties.anonymousSession().ttl();
        Instant expiry = now.plus(ttl);
        String tokenHash = CryptoUtils.sha256(token);
        AnonymousSession newSession = new AnonymousSession(tokenHash, expiry);
        AnonymousSession session = repository.save(newSession);
        writeCookie(response, token, ttl);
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
            Duration cookieAge = remaining.isNegative() ? Duration.ZERO : remaining;
            writeCookie(response, token, cookieAge);
        });
    }

    private Instant nextExpiry(AnonymousSession session, Instant now) {
        Duration ttl = properties.anonymousSession().ttl();
        Duration maxLifetime = properties.anonymousSession().maxLifetime();
        Instant sliding = now.plus(ttl);
        Instant absolute = session.getCreatedAt().plus(maxLifetime);
        boolean slidingEndsFirst = sliding.isBefore(absolute);
        return slidingEndsFirst ? sliding : absolute;
    }

    public String tokenFrom(HttpServletRequest request) {
        return readCookie(request);
    }

    public void writeSessionCookie(HttpServletResponse response, String token, AnonymousSession session) {
        Duration remaining = Duration.between(Instant.now(), session.getExpiresAt());
        Duration cookieAge = remaining.isNegative() ? Duration.ZERO : remaining;
        writeCookie(response, token, cookieAge);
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
