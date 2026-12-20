package codes.fsk.ask.support;

import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Testcontainers;
@SpringBootTest(properties = {
        "app.auth.dev-login-enabled=true",
        "app.environment=development",
        "app.public-base-url=http://localhost:5174",
        "app.upload-dir=target/test-uploads",
        "app.rate-limit.messages-per-session-per-hour=20",
        "app.rate-limit.messages-per-ip-per-hour=40",
        "app.anonymous-session.ttl-days=180"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
public abstract class PostgresIntegrationTest {

    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    static {
        // Shared by every integration test class for the lifetime of the test JVM.
        POSTGRES.start();
    }
}
