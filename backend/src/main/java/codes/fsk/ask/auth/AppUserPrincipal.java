package codes.fsk.ask.auth;

import java.io.Serializable;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public class AppUserPrincipal implements Serializable {

    private static final long serialVersionUID = -3138084031992857599L;

    private final UUID userId;
    private final int sessionVersion;
    private final boolean admin;
    @Getter(AccessLevel.NONE)
    private final String name;

    public static AppUserPrincipal of(UUID userId, boolean admin, String name) {
        return new AppUserPrincipal(userId, 0, admin, name);
    }

    public static AppUserPrincipal of(UUID userId, boolean admin, String name, int sessionVersion) {
        return new AppUserPrincipal(userId, sessionVersion, admin, name);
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
