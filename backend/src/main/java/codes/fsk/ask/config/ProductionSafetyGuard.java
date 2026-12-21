package codes.fsk.ask.config;

import jakarta.annotation.PostConstruct;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Component
@RequiredArgsConstructor
@Slf4j
public class ProductionSafetyGuard {

    private final AppProperties properties;
    private final Environment environment;

    @PostConstruct
    public void verify() {
        boolean prodProfile = environment.matchesProfiles("prod", "production");
        boolean production = properties.production() || prodProfile;
        boolean devLoginInProduction = production && properties.auth().devLoginEnabled();
        if (devLoginInProduction) {
            throw new IllegalStateException("Geliştirme girişi üretim ortamında etkinleştirilemez (DEV_LOGIN_ENABLED).");
        }
        if (production) {
            boolean cookieInsecure = !properties.cookieSecure();
            if (cookieInsecure) {
                throw new IllegalStateException("Üretim ortamında COOKIE_SECURE=true olmalıdır.");
            }
            String secret = properties.hmacSecret();
            boolean weakSecret = secret == null || secret.length() < 32 || secret.contains("local-development");
            if (weakSecret) {
                throw new IllegalStateException("Üretim ortamında en az 32 karakterlik APP_HMAC_SECRET tanımlanmalıdır.");
            }
            String baseUrl = properties.baseUrl();
            boolean insecureBaseUrl = !baseUrl.startsWith("https://");
            if (insecureBaseUrl) {
                throw new IllegalStateException("Üretim ortamında PUBLIC_BASE_URL https ile başlamalıdır.");
            }
            String storageType = environment.getProperty("app.storage.type", "filesystem").trim();
            boolean productionStorageIsR2 = "r2".equalsIgnoreCase(storageType);
            if (!productionStorageIsR2) {
                throw new IllegalStateException("Üretim ortamında STORAGE_TYPE=r2 olmalıdır.");
            }
            boolean mailEnabled = Boolean.parseBoolean(environment.getProperty("app.mail.enabled", "false"));
            String mailKey = environment.getProperty("app.mail.api-key", "");
            String mailFrom = environment.getProperty("app.mail.from-address", "");
            String mailUrl = environment.getProperty("app.mail.api-url", "https://api.brevo.com/v3/smtp/email");
            if (!mailEnabled) {
                throw new IllegalStateException("Üretim ortamında MAIL_ENABLED=true olmalıdır.");
            }
            if (mailKey.isBlank() || mailFrom.isBlank()) {
                throw new IllegalStateException(
                        "Üretim ortamında BREVO_API_KEY ve MAIL_FROM_ADDRESS tanımlanmalıdır.");
            }
            if (!"https://api.brevo.com/v3/smtp/email".equals(mailUrl.trim())) {
                throw new IllegalStateException("Üretim ortamında e-posta API adresi Brevo olmalıdır.");
            }
            AppProperties.Captcha captcha = properties.captcha();
            boolean captchaMisconfigured = captcha.enabled() && !captcha.usable();
            if (captchaMisconfigured) {
                throw new IllegalStateException(
                        "CAPTCHA_ENABLED=true iken TURNSTILE_SITE_KEY ve TURNSTILE_SECRET_KEY tanımlanmalıdır.");
            }
        }
        if (properties.auth().devLoginEnabled()) {
            log.warn("Geliştirme girişi etkin. Bu özellik yalnızca yerel geliştirme içindir.");
        }
    }
}
