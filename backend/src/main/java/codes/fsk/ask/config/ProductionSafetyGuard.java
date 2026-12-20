package codes.fsk.ask.config;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

@Component
public class ProductionSafetyGuard {

    private static final Logger log = LoggerFactory.getLogger(ProductionSafetyGuard.class);

    private final AppProperties properties;
    private final Environment environment;

    public ProductionSafetyGuard(AppProperties properties, Environment environment) {
        this.properties = properties;
        this.environment = environment;
    }

    @PostConstruct
    public void verify() {
        boolean prodProfile = environment.matchesProfiles("prod", "production");
        boolean production = properties.production() || prodProfile;
        if (production && properties.auth().devLoginEnabled()) {
            throw new IllegalStateException("Geliştirme girişi üretim ortamında etkinleştirilemez (DEV_LOGIN_ENABLED).");
        }
        if (production) {
            if (!properties.cookieSecure()) {
                throw new IllegalStateException("Üretim ortamında COOKIE_SECURE=true olmalıdır.");
            }
            String secret = properties.hmacSecret();
            if (secret == null || secret.length() < 32 || secret.contains("local-development")) {
                throw new IllegalStateException("Üretim ortamında en az 32 karakterlik APP_HMAC_SECRET tanımlanmalıdır.");
            }
            if (!properties.baseUrl().startsWith("https://")) {
                throw new IllegalStateException("Üretim ortamında PUBLIC_BASE_URL https ile başlamalıdır.");
            }
        }
        if (properties.auth().devLoginEnabled()) {
            log.warn("Geliştirme girişi etkin. Bu özellik yalnızca yerel geliştirme içindir.");
        }
    }
}
