package codes.fsk.ask.sharing;

import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class SpaController {

    private static final MediaType HTML = new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8);

    private final OpenGraphController openGraph;

    public SpaController(OpenGraphController openGraph) {
        this.openGraph = openGraph;
    }

    @GetMapping(value = {
            "/",
            "/{path:^(?!api$|actuator$|uploads$|oauth2$|login$|assets$|fonts$)[^\\.]+}",
            "/{path:^(?!api$|actuator$|uploads$|oauth2$|login$|assets$|fonts$)[^\\.]+}/**"
    }, produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> spa(HttpServletRequest request) {
        String path = request.getRequestURI();
        return ResponseEntity.ok()
                .contentType(HTML)
                .cacheControl(CacheControl.noCache())
                .header("X-Content-Type-Options", "nosniff")
                .body(openGraph.renderIndex(path));
    }
}
