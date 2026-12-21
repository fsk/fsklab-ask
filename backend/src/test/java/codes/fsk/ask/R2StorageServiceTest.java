package codes.fsk.ask;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import codes.fsk.ask.config.AppProperties;
import codes.fsk.ask.storage.R2StorageService;
import codes.fsk.ask.storage.StorageException;
import codes.fsk.ask.storage.StorageKeys;
import codes.fsk.ask.storage.StorageProperties;
import codes.fsk.ask.storage.StorageRegistry;
import codes.fsk.ask.storage.StorageService;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class R2StorageServiceTest {

    private HttpServer server;
    private final Map<String, byte[]> objects = new ConcurrentHashMap<>();
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private R2StorageService storage;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", this::handle);
        server.start();
        String endpoint = "http://127.0.0.1:" + server.getAddress().getPort();
        storage = new R2StorageService(new StorageProperties(
                "r2", "ask-fsklab", "account", "test-access-key", "test-secret-key", endpoint, "auto"));
    }

    @AfterEach
    void stop() {
        storage.close();
        server.stop(0);
    }

    private void handle(HttpExchange exchange) throws IOException {
        String path = URLDecoder.decode(exchange.getRequestURI().getPath(), StandardCharsets.UTF_8);
        String method = exchange.getRequestMethod();
        requests.add(method + " " + path + " auth=" + (exchange.getRequestHeaders().getFirst("Authorization") != null));
        String prefix = "/ask-fsklab/";
        if (!path.startsWith(prefix)) {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
            return;
        }
        String key = path.substring(prefix.length());
        byte[] body = exchange.getRequestBody().readAllBytes();
        switch (method) {
            case "PUT" -> {
                String source = exchange.getRequestHeaders().getFirst("x-amz-copy-source");
                if (source != null) {
                    String sourceKey = URLDecoder.decode(source, StandardCharsets.UTF_8)
                            .replaceFirst("^/?ask-fsklab/", "");
                    byte[] content = objects.get(sourceKey);
                    if (content == null) {
                        notFound(exchange);
                        return;
                    }
                    objects.put(key, content);
                    byte[] response = ("<CopyObjectResult><ETag>\"copy\"</ETag><LastModified>2026-01-01T00:00:00.000Z</LastModified></CopyObjectResult>")
                            .getBytes(StandardCharsets.UTF_8);
                    exchange.getResponseHeaders().add("Content-Type", "application/xml");
                    exchange.sendResponseHeaders(200, response.length);
                    exchange.getResponseBody().write(response);
                } else {
                    objects.put(key, body);
                    exchange.getResponseHeaders().add("ETag", "\"put\"");
                    exchange.sendResponseHeaders(200, -1);
                }
            }
            case "GET" -> {
                byte[] content = objects.get(key);
                if (content == null) {
                    notFound(exchange);
                    return;
                }
                exchange.getResponseHeaders().add("Content-Type", "image/webp");
                exchange.getResponseHeaders().add("ETag", "\"get\"");
                exchange.sendResponseHeaders(200, content.length);
                exchange.getResponseBody().write(content);
            }
            case "HEAD" -> {
                byte[] content = objects.get(key);
                if (content == null) {
                    exchange.sendResponseHeaders(404, -1);
                } else {
                    exchange.getResponseHeaders().add("Content-Type", "image/webp");
                    exchange.getResponseHeaders().add("Content-Length", String.valueOf(content.length));
                    exchange.getResponseHeaders().add("ETag", "\"head\"");
                    exchange.sendResponseHeaders(200, -1);
                }
            }
            case "DELETE" -> {
                objects.remove(key);
                exchange.sendResponseHeaders(204, -1);
            }
            default -> exchange.sendResponseHeaders(405, -1);
        }
        exchange.close();
    }

    private void notFound(HttpExchange exchange) throws IOException {
        byte[] response = "<Error><Code>NoSuchKey</Code><Message>missing</Message></Error>".getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/xml");
        exchange.sendResponseHeaders(404, response.length);
        exchange.getResponseBody().write(response);
        exchange.close();
    }

    @Test
    void uploadDownloadCopyMetadataAndDeleteUseS3CompatibleApi() throws Exception {
        String source = StorageKeys.avatarKey("furkan");
        String target = StorageKeys.avatarKey("fsk");
        byte[] content = "RIFF....WEBPcontent".getBytes(StandardCharsets.UTF_8);

        storage.upload(source, content, "image/webp");
        assertThat(objects.get(source)).isEqualTo(content);
        assertThat(storage.metadata(source).contentLength()).isEqualTo(content.length);
        try (StorageService.StoredObject object = storage.download(source)) {
            assertThat(object.content().readAllBytes()).isEqualTo(content);
            assertThat(object.contentType()).isEqualTo("image/webp");
        }

        storage.copy(source, target);
        assertThat(objects.get(target)).isEqualTo(content);
        assertThat(storage.metadata(target).contentLength()).isEqualTo(content.length);

        storage.delete(source);
        assertThat(objects).doesNotContainKey(source);
        storage.delete(source);
        assertThatThrownBy(() -> storage.metadata(source))
                .isInstanceOf(StorageException.class)
                .matches(ex -> ((StorageException) ex).isNotFound());
        assertThat(requests).allMatch(request -> request.startsWith("PUT /ask-fsklab/users/")
                || request.startsWith("GET /ask-fsklab/users/")
                || request.startsWith("HEAD /ask-fsklab/users/")
                || request.startsWith("DELETE /ask-fsklab/users/"));
        assertThat(requests).allMatch(request -> request.endsWith("auth=true"));
    }

    @Test
    void arbitraryObjectKeysAreRejected() {
        assertThatThrownBy(() -> storage.download("../secret"))
                .isInstanceOf(StorageException.class);
        assertThatThrownBy(() -> storage.delete("users/furkan/avatar/../../other.webp"))
                .isInstanceOf(StorageException.class);
    }

    @Test
    void objectKeysFollowRequiredStructure() {
        assertThat(StorageKeys.avatarKey("f"))
                .matches("^users/f/avatar/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.webp$");
    }

    @Test
    void missingR2ConfigurationFailsStartupClearlyAndFilesystemNeedsNoCredentials() {
        AppProperties app = new AppProperties(
                "http://localhost", "development", "", "target/test-uploads", false,
                "0123456789abcdef0123456789abcdef", "",
                new AppProperties.Auth(false),
                new AppProperties.AnonymousSession(180, 365),
                new AppProperties.Retention(true, 30, 365, 90, 180),
                new AppProperties.Limits(1000, 1, 200),
                new AppProperties.RateLimit(true, 20, 40, 10, 30, 120),
                new AppProperties.Moderation(true, "HOLD", "", 10),
                new AppProperties.Captcha(false, "turnstile", "", "", false, 8));
        assertThatThrownBy(() -> new StorageRegistry(
                new StorageProperties("r2", "ask-fsklab", "", "", "", "", "auto"), app))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("R2_ACCOUNT_ID")
                .hasMessageContaining("R2_ACCESS_KEY_ID")
                .hasMessageContaining("R2_SECRET_ACCESS_KEY");
        StorageRegistry filesystem = new StorageRegistry(
                new StorageProperties("filesystem", "", "", "", "", "", ""), app);
        assertThat(filesystem.active().type()).isEqualTo("filesystem");
        assertThatThrownBy(() -> new StorageRegistry(
                new StorageProperties("unknown", "", "", "", "", "", ""), app))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("STORAGE_TYPE");
    }
}
