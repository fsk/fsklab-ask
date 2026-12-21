package codes.fsk.ask.anonymous;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import lombok.RequiredArgsConstructor;

@RestController
@RequiredArgsConstructor
public class AnonymousSessionController {

    private final AnonymousSessionService anonymousSessions;

    @PostMapping("/api/anonymous/session")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void initialize(HttpServletRequest request, HttpServletResponse response) {
        anonymousSessions.resolveOrCreate(request, response);
    }
}
