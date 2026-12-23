package codes.fsk.ask;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import codes.fsk.ask.sharing.ProfileShareCardOptions;
import codes.fsk.ask.support.PostgresIntegrationTest;
import codes.fsk.ask.support.TestClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

class ProfileShareCardIntegrationTest extends PostgresIntegrationTest {

    private static final AtomicInteger SEQ = new AtomicInteger();

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired JdbcTemplate jdbc;

    private TestClient client() {
        return new TestClient(mvc, mapper);
    }

    private String unique(String prefix) {
        return prefix + SEQ.incrementAndGet() + "_" + (System.nanoTime() % 100000);
    }

    private TestClient owner(String username, String displayName) throws Exception {
        TestClient owner = client();
        owner.login(username + "@example.com", displayName);
        MvcResult result = owner.postRequest("/api/auth/onboarding", Map.of(
                "username", username, "displayName", displayName, "questionPrompt", "Sor bakalım"));
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return owner;
    }

    private static BufferedImage png(MvcResult result) throws Exception {
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getResponse().getContentType()).isEqualTo("image/png");
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(result.getResponse().getContentAsByteArray()));
        assertThat(image.getWidth()).isEqualTo(1200);
        assertThat(image.getHeight()).isEqualTo(630);
        return image;
    }

    @Test
    void everyThemeAndTitleCombinationRendersPublicly() throws Exception {
        String username = unique("card");
        owner(username, "Şükrü Çağrı");
        TestClient anonymous = client();
        byte[] previous = null;
        for (ProfileShareCardOptions.Theme theme : ProfileShareCardOptions.Theme.values()) {
            for (ProfileShareCardOptions.Title title : ProfileShareCardOptions.TITLES) {
                MvcResult result = anonymous.getRequest("/api/og/profiles/" + username + ".png?theme=" + theme.id()
                        + "&title=" + title.id());
                png(result);
                byte[] bytes = result.getResponse().getContentAsByteArray();
                if (previous != null) {
                    assertThat(Arrays.equals(previous, bytes)).isFalse();
                }
                previous = bytes;
            }
        }
    }

    @Test
    void metadataIsInTheInitialHtmlAndReflectsSelection() throws Exception {
        String username = unique("meta");
        owner(username, "Gülşen");
        TestClient anonymous = client();

        String defaults = anonymous.getRequest("/" + username).getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(defaults).contains("property=\"og:title\"");
        assertThat(defaults).contains("property=\"og:description\"");
        assertThat(defaults).contains("property=\"og:image\"");
        assertThat(defaults).contains("property=\"og:image:secure_url\"");
        assertThat(defaults).contains("property=\"og:image:width\" content=\"1200\"");
        assertThat(defaults).contains("property=\"og:image:height\" content=\"630\"");
        assertThat(defaults).contains("property=\"og:image:type\" content=\"image/png\"");
        assertThat(defaults).contains("property=\"og:image:alt\"");
        assertThat(defaults).contains("property=\"og:url\"");
        assertThat(defaults).contains("property=\"og:type\" content=\"profile\"");
        assertThat(defaults).contains("property=\"og:site_name\"");
        assertThat(defaults).contains("name=\"twitter:card\" content=\"summary_large_image\"");
        assertThat(defaults).contains("name=\"twitter:title\"");
        assertThat(defaults).contains("name=\"twitter:description\"");
        assertThat(defaults).contains("name=\"twitter:image\"");
        assertThat(defaults).contains("name=\"twitter:image:alt\"");
        assertThat(defaults).contains("/api/og/profiles/" + username + ".png?theme=midnight&amp;title=1");
        assertThat(defaults).doesNotContain(username + "@example.com");

        String selected = anonymous.getRequest("/" + username + "?theme=aurora&title=4")
                .getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(selected).contains("theme=aurora&amp;title=4");
        assertThat(selected).contains("Bana söyleyemediğin ne var?");
        assertThat(selected).contains("/" + username + "?theme=aurora&amp;title=4");

        String invalid = anonymous.getRequest("/" + username + "?theme=%3Cscript%3E&title=99")
                .getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(invalid).contains("theme=midnight&amp;title=1");
        assertThat(invalid).doesNotContain("<script>");
        assertThat(invalid).doesNotContain("title=99");
    }

    @Test
    void invalidParametersFallBackAndMissingProfilesStayHidden() throws Exception {
        String username = unique("safe");
        owner(username, "Güvenli");
        TestClient anonymous = client();

        byte[] defaults = anonymous.getRequest("/api/og/profiles/" + username + ".png")
                .getResponse().getContentAsByteArray();
        byte[] invalid = anonymous.getRequest("/api/og/profiles/" + username + ".png?theme=nope&title=0")
                .getResponse().getContentAsByteArray();
        assertThat(invalid).isEqualTo(defaults);

        assertThat(anonymous.getRequest("/api/og/profiles/" + unique("yok") + ".png").getResponse().getStatus()).isEqualTo(404);
        String missing = anonymous.getRequest("/" + unique("yok")).getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(missing).doesNotContain("/api/og/profiles/");
    }

    @Test
    void deletedProfileIsNotExposed() throws Exception {
        String username = unique("gone");
        TestClient owner = owner(username, "Silinecek");
        MvcResult deletion = owner.perform(MockMvcRequestBuilders.delete("/api/auth/account")
                .contentType("application/json")
                .content(mapper.writeValueAsString(Map.of("confirmation", username))), null);
        assertThat(deletion.getResponse().getStatus()).isIn(200, 204);

        TestClient anonymous = client();
        assertThat(anonymous.getRequest("/api/og/profiles/" + username + ".png").getResponse().getStatus()).isEqualTo(404);
        String html = anonymous.getRequest("/" + username).getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(html).doesNotContain("/api/og/profiles/" + username);
    }

    @Test
    void avatarAndCacheHeadersFollowProfileChanges() throws Exception {
        String username = unique("foto");
        TestClient owner = owner(username, "Fotoğraf");
        TestClient anonymous = client();

        MvcResult before = anonymous.getRequest("/api/og/profiles/" + username + ".png?theme=minimal&title=2");
        png(before);
        String etag = before.getResponse().getHeader("ETag");
        assertThat(etag).isNotBlank();
        assertThat(before.getResponse().getHeader("Cache-Control")).contains("public");

        MvcResult cached = anonymous.perform(get("/api/og/profiles/" + username + ".png?theme=minimal&title=2")
                .header("If-None-Match", etag), null);
        assertThat(cached.getResponse().getStatus()).isEqualTo(304);

        BufferedImage source = new BufferedImage(80, 80, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = source.createGraphics();
        graphics.setColor(Color.RED);
        graphics.fillRect(0, 0, 80, 80);
        graphics.dispose();
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(source, "png", output);
        MockMultipartFile file = new MockMultipartFile("file", "a.png", "image/png", output.toByteArray());
        MvcResult upload = owner.perform(MockMvcRequestBuilders.multipart("/api/auth/avatar").file(file), null);
        assertThat(upload.getResponse().getStatus()).isBetween(200, 299);

        MvcResult after = anonymous.getRequest("/api/og/profiles/" + username + ".png?theme=minimal&title=2");
        png(after);
        assertThat(after.getResponse().getHeader("ETag")).isNotEqualTo(etag);
        assertThat(after.getResponse().getContentAsByteArray()).isNotEqualTo(before.getResponse().getContentAsByteArray());

        jdbc.update("update profiles set display_name = ? where username_normalized = ?", "Yeni Ad", username);
        MvcResult renamed = anonymous.getRequest("/api/og/profiles/" + username + ".png?theme=minimal&title=2");
        assertThat(renamed.getResponse().getHeader("ETag")).isNotEqualTo(after.getResponse().getHeader("ETag"));
    }

    @Test
    void publishedConversationHasDynamicMetadataAndPublicImage() throws Exception {
        String username = unique("conv");
        TestClient owner = owner(username, "Cevaplayan");
        assertThat(owner.putRequest("/api/owner/settings", Map.of("visibilityMode", "AUTOMATIC_PUBLICATION"))
                .getResponse().getStatus()).isEqualTo(200);
        TestClient anonymous = client();
        MvcResult submitted = anonymous.postRequest("/api/public/profiles/" + username + "/conversations", Map.of(
                "category", "SORU", "content", "Gizli soru içeriği", "acknowledgedPublic", true));
        String id = anonymous.json(submitted).get("conversationId").asText();
        assertThat(owner.postRequest("/api/conversations/" + id + "/replies", Map.of("content", "Açık cevap")).getResponse().getStatus())
                .isBetween(200, 299);

        String html = client().getRequest("/" + username + "/c/" + id + "?theme=minimal")
                .getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(html).contains("name=\"twitter:card\" content=\"summary_large_image\"");
        assertThat(html).contains("property=\"og:title\"");
        assertThat(html).contains("property=\"og:description\"");
        assertThat(html).contains("property=\"og:url\"");
        assertThat(html).contains("name=\"twitter:image\"");
        assertThat(html).contains("/api/og/conversations/" + id + ".png?theme=minimal");
        assertThat(html).contains("Anonim bir soruyu cevapladım.");

        MvcResult image = client().getRequest("/api/og/conversations/" + id + ".png?theme=aurora");
        png(image);
        String etag = image.getResponse().getHeader("ETag");
        MvcResult cached = client().perform(get("/api/og/conversations/" + id + ".png?theme=aurora")
                .header("If-None-Match", etag), null);
        assertThat(cached.getResponse().getStatus()).isEqualTo(304);

        assertThat(owner.postRequest("/api/owner/conversations/" + id + "/hide", Map.of()).getResponse().getStatus()).isEqualTo(200);
        assertThat(client().getRequest("/api/og/conversations/" + id + ".png?theme=aurora").getResponse().getStatus()).isEqualTo(404);
        String hidden = client().getRequest("/" + username + "/c/" + id + "?theme=aurora")
                .getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(hidden).doesNotContain("Gizli soru içeriği");
        assertThat(hidden).doesNotContain("/api/og/conversations/" + id);
    }

    @Test
    void longUsernameCardRenders() throws Exception {
        String username = ("uzun" + SEQ.incrementAndGet() + "abcdefghijklmnopqrstuvwxyz").substring(0, 30);
        owner(username, "Uzun Kullanıcı");
        png(client().getRequest("/api/og/profiles/" + username + ".png?theme=aurora&title=5"));
    }
}
