package codes.fsk.ask.sharing;

import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import lombok.RequiredArgsConstructor;

@Controller
@RequiredArgsConstructor
public class SpaController {

    private static final MediaType HTML = new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8);

    private final OpenGraphService openGraph;

    @GetMapping(value = {
            "/",
            "/{path:^(?!api$|actuator$|uploads$|oauth2$|login$|assets$|fonts$)[^\\.]+}",
            "/{path:^(?!api$|actuator$|uploads$|oauth2$|login$|assets$|fonts$)[^\\.]+}/**"
    }, produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> spa(HttpServletRequest request) {
        String path = request.getRequestURI();
        String html = openGraph.renderIndex(path, request.getParameter("theme"), request.getParameter("title"));
        return ResponseEntity.ok()
                .contentType(HTML)
                .cacheControl(CacheControl.noCache())
                .header("X-Content-Type-Options", "nosniff")
                .header("Referrer-Policy", sensitivePath(path) ? "no-referrer" : "strict-origin-when-cross-origin")
                .body(html);
    }

    private boolean sensitivePath(String path) {
        return path.equals("/eposta-dogrula")
                || path.equals("/sifre-sifirla")
                || path.equals("/sifremi-unuttum")
                || path.equals("/eposta-dogrulama-bekleniyor");
    }
}
