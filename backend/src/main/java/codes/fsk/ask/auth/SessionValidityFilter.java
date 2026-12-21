package codes.fsk.ask.auth;

import codes.fsk.ask.user.UserRepository;
import codes.fsk.ask.user.UserRepository.SessionState;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

@RequiredArgsConstructor
public class SessionValidityFilter extends OncePerRequestFilter {

    private final CurrentUser currentUser;
    private final UserRepository users;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Optional<AppUserPrincipal> principal = currentUser.principal();
        if (principal.isPresent()) {
            UUID userId = principal.get().getUserId();
            SessionState state = users.findSessionState(userId).orElse(null);
            boolean invalid = state == null
                    || state.getDeletedAt() != null
                    || state.getEmailVerifiedAt() == null
                    || state.getSessionVersion() != principal.get().getSessionVersion();
            if (invalid) {
                SecurityContextHolder.clearContext();
                HttpSession session = request.getSession(false);
                if (session != null) {
                    session.invalidate();
                }
            }
        }
        chain.doFilter(request, response);
    }
}
