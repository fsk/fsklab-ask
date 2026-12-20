package codes.fsk.ask.security;

import codes.fsk.ask.common.ApiException;
import codes.fsk.ask.common.CryptoUtils;
import codes.fsk.ask.config.AppProperties;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class RateLimiter {

    private final Map<String, Deque<Instant>> windows = new ConcurrentHashMap<>();
    private final AppProperties properties;

    public RateLimiter(AppProperties properties) {
        this.properties = properties;
    }

    public String clientKey(HttpServletRequest request) {
        String ip = request.getRemoteAddr();
        if (ip == null || ip.isBlank()) {
            ip = "unknown";
        }
        return CryptoUtils.hmacSha256(properties.hmacSecret(), "ip:" + ip);
    }

    public void check(String bucket, String key, int limit, Duration window) {
        if (!properties.rateLimit().enabled()) {
            return;
        }
        if (!tryAcquire(bucket, key, limit, window)) {
            throw ApiException.tooMany("Çok fazla istek gönderdin. Lütfen biraz bekleyip tekrar dene.");
        }
    }

    public boolean tryAcquire(String bucket, String key, int limit, Duration window) {
        String mapKey = bucket + ":" + key;
        Instant now = Instant.now();
        Instant cutoff = now.minus(window);
        Deque<Instant> deque = windows.computeIfAbsent(mapKey, ignored -> new ArrayDeque<>());
        synchronized (deque) {
            while (!deque.isEmpty() && deque.peekFirst().isBefore(cutoff)) {
                deque.pollFirst();
            }
            if (deque.size() >= limit) {
                return false;
            }
            deque.addLast(now);
            return true;
        }
    }

    public int count(String bucket, String key, Duration window) {
        Deque<Instant> deque = windows.get(bucket + ":" + key);
        if (deque == null) {
            return 0;
        }
        Instant cutoff = Instant.now().minus(window);
        synchronized (deque) {
            return (int) deque.stream().filter(time -> !time.isBefore(cutoff)).count();
        }
    }

    @Scheduled(fixedDelay = 600_000)
    public void cleanup() {
        Instant cutoff = Instant.now().minus(Duration.ofHours(2));
        windows.entrySet().removeIf(entry -> {
            Deque<Instant> deque = entry.getValue();
            synchronized (deque) {
                while (!deque.isEmpty() && deque.peekFirst().isBefore(cutoff)) {
                    deque.pollFirst();
                }
                return deque.isEmpty();
            }
        });
    }

    public void reset() {
        windows.clear();
    }
}
