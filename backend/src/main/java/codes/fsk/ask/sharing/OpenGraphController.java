package codes.fsk.ask.sharing;

import java.util.UUID;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;

@Controller
@RequiredArgsConstructor
public class OpenGraphController {

    private final OpenGraphService openGraphService;

    @GetMapping("/api/og/default.png")
    public ResponseEntity<byte[]> defaultImage() {
        byte[] image = openGraphService.defaultImage();
        return png(image);
    }

    @GetMapping("/api/og/profiles/{username}.png")
    public ResponseEntity<byte[]> profileImage(
            @PathVariable String username,
            @RequestParam(required = false) String theme,
            @RequestParam(required = false) String title,
            @RequestHeader(name = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) {
        ProfileShareCardService.Card card;
        try {
            card = openGraphService.profileCard(username, theme, title);
        } catch (IllegalStateException ex) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .cacheControl(CacheControl.noStore())
                    .build();
        }
        if (card == null) {
            return ResponseEntity.notFound().build();
        }
        CacheControl cache = CacheControl.maxAge(5, TimeUnit.MINUTES).cachePublic();
        if (ifNoneMatch != null && matches(ifNoneMatch, card.etag())) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED)
                    .eTag(card.etag())
                    .cacheControl(cache)
                    .header("X-Content-Type-Options", "nosniff")
                    .build();
        }
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_PNG)
                .eTag(card.etag())
                .cacheControl(cache)
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline")
                .body(card.png());
    }

    private static boolean matches(String header, String etag) {
        for (String part : header.split(",")) {
            String candidate = part.trim();
            if (candidate.startsWith("W/")) {
                candidate = candidate.substring(2);
            }
            if (candidate.equals(etag) || "*".equals(candidate)) {
                return true;
            }
        }
        return false;
    }

    @GetMapping("/api/og/conversations/{id}.png")
    public ResponseEntity<byte[]> conversationImage(
            @PathVariable UUID id,
            @RequestParam(required = false) String theme,
            @RequestHeader(name = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) {
        ProfileShareCardService.Card card;
        try {
            card = openGraphService.conversationCard(id, theme);
        } catch (IllegalStateException ex) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .cacheControl(CacheControl.noStore())
                    .build();
        }
        if (card == null) {
            return ResponseEntity.notFound().cacheControl(CacheControl.noStore()).build();
        }
        CacheControl cache = CacheControl.maxAge(5, TimeUnit.MINUTES).cachePublic();
        if (ifNoneMatch != null && matches(ifNoneMatch, card.etag())) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED)
                    .eTag(card.etag())
                    .cacheControl(cache)
                    .header("X-Content-Type-Options", "nosniff")
                    .build();
        }
        return ResponseEntity.ok()
                .contentType(MediaType.IMAGE_PNG)
                .eTag(card.etag())
                .cacheControl(cache)
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline")
                .body(card.png());
    }

    private ResponseEntity<byte[]> png(byte[] bytes) {
        return ResponseEntity.status(HttpStatus.OK)
                .contentType(MediaType.IMAGE_PNG)
                .cacheControl(CacheControl.maxAge(10, TimeUnit.MINUTES).cachePublic())
                .body(bytes);
    }
}
