package codes.fsk.ask;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import codes.fsk.ask.config.AppProperties;
import codes.fsk.ask.config.ProductionSafetyGuard;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class ProductionSafetyGuardTest {

    private AppProperties properties(String environment, boolean devLogin, boolean secure, String secret, String baseUrl) {
        return new AppProperties(
                baseUrl, environment, "", "./data", secure, secret, "",
                new AppProperties.Auth(devLogin),
                new AppProperties.AnonymousSession(180, 365),
                new AppProperties.Retention(true, 30, 365, 90, 180),
                new AppProperties.Limits(1000, 1, 200),
                new AppProperties.RateLimit(true, 20, 40, 10, 30, 120),
                new AppProperties.Moderation(true, "HOLD", "", 10),
                new AppProperties.Captcha(false, "turnstile", "", "", false, 8));
    }

    @Test
    void developmentLoginCannotBeEnabledInProduction() {
        ProductionSafetyGuard guard = new ProductionSafetyGuard(
                properties("production", true, true, "0123456789abcdef0123456789abcdef", "https://ask.fsk.codes"),
                new MockEnvironment());
        assertThatThrownBy(guard::verify)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Geliştirme girişi");
    }

    @Test
    void productionProfileAlsoBlocksDevelopmentLogin() {
        MockEnvironment environment = new MockEnvironment();
        environment.setActiveProfiles("prod");
        ProductionSafetyGuard guard = new ProductionSafetyGuard(
                properties("development", true, true, "0123456789abcdef0123456789abcdef", "https://ask.fsk.codes"),
                environment);
        assertThatThrownBy(guard::verify).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void productionRequiresSecureCookies() {
        ProductionSafetyGuard guard = new ProductionSafetyGuard(
                properties("production", false, false, "0123456789abcdef0123456789abcdef", "https://ask.fsk.codes"),
                new MockEnvironment());
        assertThatThrownBy(guard::verify).hasMessageContaining("COOKIE_SECURE");
    }
}
