package codes.fsk.ask.auth;

import codes.fsk.ask.common.ApiException;
import java.util.Optional;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

@Component
public class CurrentUser {

    public Optional<AppUserPrincipal> principal() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            return Optional.empty();
        }
        if (authentication.getPrincipal() instanceof AppUserPrincipal principal) {
            return Optional.of(principal);
        }
        return Optional.empty();
    }

    public Optional<UUID> userId() {
        return principal().map(AppUserPrincipal::getUserId);
    }

    public AppUserPrincipal require() {
        return principal().orElseThrow(() -> ApiException.unauthorized("Devam etmek için giriş yapmalısın."));
    }

    public UUID requireUserId() {
        return require().getUserId();
    }

    public AppUserPrincipal requireAdmin() {
        AppUserPrincipal principal = require();
        if (!principal.isAdmin()) {
            throw ApiException.forbidden("Bu alan yalnızca yöneticilere açıktır.");
        }
        return principal;
    }

    public boolean isAdmin() {
        return principal().map(AppUserPrincipal::isAdmin).orElse(false);
    }
}
