package codes.fsk.ask.auth;

import java.io.Serializable;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

public class AppUserPrincipal implements Serializable {

    private final UUID userId;
    private final boolean admin;
    private final String name;

    public AppUserPrincipal(UUID userId, boolean admin, String name) {
        this.userId = userId;
        this.admin = admin;
        this.name = name;
    }

    public static AppUserPrincipal of(UUID userId, boolean admin, String name) {
        return new AppUserPrincipal(userId, admin, name);
    }

    public UUID getUserId() {
        return userId;
    }

    public boolean isAdmin() {
        return admin;
    }

    public Collection<? extends GrantedAuthority> getAuthorities() {
        if (admin) {
            return List.of(new SimpleGrantedAuthority("ROLE_USER"), new SimpleGrantedAuthority("ROLE_ADMIN"));
        }
        return List.of(new SimpleGrantedAuthority("ROLE_USER"));
    }

    public String getName() {
        return name == null ? userId.toString() : name;
    }
}
