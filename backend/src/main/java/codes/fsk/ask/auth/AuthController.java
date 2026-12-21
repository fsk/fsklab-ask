package codes.fsk.ask.auth;

import codes.fsk.ask.auth.AuthDtos.DeleteAccountRequest;
import codes.fsk.ask.auth.AuthDtos.DevLoginRequest;
import codes.fsk.ask.auth.AuthDtos.LoginRequest;
import codes.fsk.ask.auth.AuthDtos.RegisterRequest;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @GetMapping("/api/config")
    public Map<String, Object> config() {
        return authService.config();
    }

    @GetMapping("/api/auth/csrf")
    public Map<String, String> csrf(CsrfToken token) {
        return authService.csrf(token);
    }

    @GetMapping("/api/auth/me")
    public Map<String, Object> me() {
        return authService.me();
    }

    @PostMapping("/api/auth/dev-login")
    public Map<String, Object> devLogin(@RequestBody DevLoginRequest request,
                                        HttpServletRequest httpRequest, HttpServletResponse response) {
        return authService.devLogin(request, httpRequest, response);
    }

    @PostMapping("/api/auth/register")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> register(@RequestBody RegisterRequest request,
                                        HttpServletRequest httpRequest, HttpServletResponse response) {
        return authService.register(request, httpRequest, response);
    }

    @PostMapping("/api/auth/login")
    public Map<String, Object> login(@RequestBody LoginRequest request,
                                     HttpServletRequest httpRequest, HttpServletResponse response) {
        return authService.login(request, httpRequest, response);
    }

    @DeleteMapping("/api/auth/account")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteAccount(@RequestBody(required = false) DeleteAccountRequest request,
                              HttpServletRequest httpRequest) {
        authService.deleteAccount(request, httpRequest);
    }
}
