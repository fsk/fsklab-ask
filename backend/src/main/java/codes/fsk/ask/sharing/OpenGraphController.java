package codes.fsk.ask.sharing;

import java.util.UUID;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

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
    public ResponseEntity<byte[]> profileImage(@PathVariable String username) {
        byte[] png = openGraphService.profileImage(username);
        if (png == null) {
            return ResponseEntity.notFound().build();
        }
        return png(png);
    }

    @GetMapping("/api/og/conversations/{id}.png")
    public ResponseEntity<byte[]> conversationImage(@PathVariable UUID id) {
        byte[] png = openGraphService.conversationImage(id);
        if (png == null) {
            return ResponseEntity.notFound().build();
        }
        return png(png);
    }

    private ResponseEntity<byte[]> png(byte[] bytes) {
        return ResponseEntity.status(HttpStatus.OK)
                .contentType(MediaType.IMAGE_PNG)
                .cacheControl(CacheControl.maxAge(10, TimeUnit.MINUTES).cachePublic())
                .body(bytes);
    }
}
