package codes.fsk.ask.analytics;

import codes.fsk.ask.analytics.AnalyticsDtos.NotificationView;
import codes.fsk.ask.analytics.AnalyticsDtos.ShareRequest;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class AnalyticsController {

    private final AnalyticsService analyticsService;

    @PostMapping("/api/public/profiles/{username}/views")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void view(@PathVariable String username, HttpServletRequest request) {
        analyticsService.view(username, request);
    }

    @PostMapping("/api/analytics/shares")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void share(@RequestBody ShareRequest request, HttpServletRequest httpRequest) {
        analyticsService.share(request, httpRequest);
    }

    @GetMapping("/api/owner/stats")
    public Map<String, Object> ownerStats() {
        return analyticsService.ownerStats();
    }

    @GetMapping("/api/owner/notifications")
    public List<NotificationView> notifications() {
        return analyticsService.notifications();
    }

    @PostMapping("/api/owner/notifications/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void readNotifications() {
        analyticsService.readNotifications();
    }

    @GetMapping("/api/owner/blocked-senders")
    public List<Map<String, Object>> blockedSenders() {
        return analyticsService.blockedSenders();
    }

    @DeleteMapping("/api/owner/blocked-senders/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unblock(@PathVariable UUID id) {
        analyticsService.unblock(id);
    }
}
