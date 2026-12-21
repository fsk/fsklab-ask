package codes.fsk.ask;

import static org.assertj.core.api.Assertions.assertThat;

import codes.fsk.ask.config.AppProperties;
import codes.fsk.ask.mail.EmailMessage;
import codes.fsk.ask.mail.EmailTemplates;
import codes.fsk.ask.support.PostgresIntegrationTest;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

@TestPropertySource(properties = {
        "app.public-base-url=https://ask.fsk.codes",
        "app.environment=development"
})
class VerificationEmailTemplateTest extends PostgresIntegrationTest {

    @Autowired EmailTemplates templates;
    @Autowired AppProperties properties;

    @Test
    void verificationEmailUsesCenteredPngLogoAndKeepsVerificationLink() throws Exception {
        String link = "https://ask.fsk.codes/eposta-dogrula#token=ornek-token";
        EmailMessage message = templates.verification("kisi@example.com", link);
        String html = message.htmlContent();

        assertThat(message.subject()).isEqualTo(EmailTemplates.VERIFICATION_SUBJECT);
        assertThat(html).contains("src=\"https://ask.fsk.codes/ask-email-logo.png\"");
        assertThat(html).contains("width=\"64\" height=\"64\"");
        assertThat(html).contains("style=\"display:block;width:64px;height:64px;");
        assertThat(html).doesNotContain(".svg");
        assertThat(html).contains("background-color:#f3f4f6");
        assertThat(html).contains("background-color:#ffffff");
        assertThat(html).contains("background-color:#d94f38");
        assertThat(html).contains("href=\"" + link + "\"");
        assertThat(html).contains(">E-posta adresimi doğrula</a>");
        assertThat(html).contains("Bu bağlantı 24 saat boyunca geçerlidir.");
        assertThat(html).contains(">ask.fsk.codes</a>");
        assertThat(message.textContent()).contains(link);
        assertThat(message.textContent()).contains("ask.fsk.codes");
        assertThat(properties.baseUrl()).isEqualTo("https://ask.fsk.codes");

        Path logo = Path.of("../frontend/public/ask-email-logo.png");
        assertThat(Files.exists(logo)).isTrue();
        BufferedImage image = ImageIO.read(logo.toFile());
        assertThat(image.getWidth()).isEqualTo(128);
        assertThat(image.getHeight()).isEqualTo(128);
        assertThat(image.getColorModel().hasAlpha()).isTrue();
        assertThat(image.getRGB(0, 0) >>> 24).isZero();
        assertThat(image.getRGB(64, 8) & 0xffffff).isEqualTo(0xd94f38);

        Path preview = Path.of("target/verification-email-preview.html");
        Files.createDirectories(preview.getParent());
        String previewHtml = html.replace(
                "https://ask.fsk.codes/ask-email-logo.png",
                logo.toAbsolutePath().toUri().toString());
        Files.writeString(preview, previewHtml);
    }

    @Test
    void passwordResetEmailKeepsItsExistingLayout() {
        String link = "https://ask.fsk.codes/sifre-sifirla#token=ornek-token";
        EmailMessage message = templates.passwordReset("kisi@example.com", link);
        assertThat(message.htmlContent()).contains("Bu bağlantı 15 dakika boyunca ge&ccedil;erlidir.");
        assertThat(message.textContent()).contains("Bu bağlantı 15 dakika boyunca geçerlidir.");
        assertThat(message.htmlContent()).contains("href=\"" + link + "\"");
        assertThat(message.htmlContent()).contains("ask • fsk.codes");
    }
}
