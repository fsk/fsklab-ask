package codes.fsk.ask;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;

import codes.fsk.ask.profile.UsernamePolicy;
import codes.fsk.ask.storage.FileSystemStorageService;
import codes.fsk.ask.storage.StorageCleanupService;
import codes.fsk.ask.storage.StorageException;
import codes.fsk.ask.storage.StorageRegistry;
import codes.fsk.ask.storage.StorageService;
import codes.fsk.ask.support.PostgresIntegrationTest;
import codes.fsk.ask.support.TestClient;
import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.support.TransactionSynchronizationManager;

class UsernameAndAvatarIntegrationTest extends PostgresIntegrationTest {

    private static final AtomicInteger SEQ = new AtomicInteger();
    private static final Path UPLOADS = Path.of("target/test-uploads");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired StorageCleanupService cleanup;
    @MockitoSpyBean StorageRegistry registry;

    private StorageService realStorage;
    private StorageService spiedStorage;

    @BeforeEach
    void spyStorage() {
        realStorage = registry.active();
        spiedStorage = org.mockito.Mockito.spy(realStorage);
        org.mockito.Mockito.doReturn(spiedStorage).when(registry).active();
        org.mockito.Mockito.doAnswer(invocation -> {
            String type = invocation.getArgument(0);
            if (type.equals(realStorage.type())) {
                return spiedStorage;
            }
            return invocation.callRealMethod();
        }).when(registry).forType(anyString());
    }

    @AfterEach
    void resetStorage() {
        org.mockito.Mockito.reset(registry);
        jdbc.execute("drop trigger if exists fail_avatar_update on profiles");
        jdbc.execute("drop function if exists fail_avatar_update()");
    }

    private TestClient client() {
        return new TestClient(mvc, mapper);
    }

    private String unique(String prefix) {
        return prefix + SEQ.incrementAndGet() + "x" + (System.nanoTime() % 100000);
    }

    private TestClient owner(String username) throws Exception {
        TestClient owner = client();
        owner.login(unique("mail") + "@example.com", "Kullanıcı");
        MvcResult result = owner.postRequest("/api/auth/onboarding", Map.of(
                "username", username, "displayName", "Kullanıcı " + username, "questionPrompt", "Sor bakalım"));
        assertThat(result.getResponse().getStatus()).as(result.getResponse().getContentAsString()).isEqualTo(201);
        return owner;
    }

    private MvcResult upload(TestClient client, byte[] content, String filename, String contentType) throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", filename, contentType, content);
        return client.perform(MockMvcRequestBuilders.multipart("/api/auth/avatar").file(file), null);
    }

    private static byte[] image(String format, int width, int height) throws Exception {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(Color.RED);
        graphics.fillRect(0, 0, width, height);
        graphics.setColor(Color.BLUE);
        graphics.fillRect(0, 0, width / 2, height / 2);
        graphics.dispose();
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        boolean written = ImageIO.write(image, format, output);
        assertThat(written).as("writer for " + format).isTrue();
        return output.toByteArray();
    }

    private String avatarKey(String username) {
        return jdbc.queryForObject("select avatar_object_key from profiles where username_normalized = ?", String.class, username);
    }

    private Path stored(String key) {
        return UPLOADS.resolve(key);
    }

    private int status(MvcResult result) {
        return result.getResponse().getStatus();
    }

    @ParameterizedTest
    @ValueSource(strings = {"f", "a", "x", "fs", "fsk", "furkan", "Furkan23", "furkan_kulaksiz", "a12", "1a",
            "abcdefghijklmnopqrstuvwxyz1234"})
    void validUsernamesAreAccepted(String username) {
        assertThat(UsernamePolicy.validationError(username)).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"123", "___", "12_34", "user name", "a/b", "../", "admin", "api", "uploads", "giris",
            "abcdefghijklmnopqrstuvwxyz12345", " kullanıcı", "şule", "a-b"})
    void invalidUsernamesAreRejected(String username) {
        assertThat(UsernamePolicy.validationError(username)).isNotNull();
    }

    @Test
    void singleAndTwoLetterUsernamesCanRegisterAndBeViewed() throws Exception {
        String suffix = "";
        TestClient single = owner("q");
        JsonNode profile = single.json(single.getRequest("/api/public/profiles/q"));
        assertThat(profile.get("username").asText()).isEqualTo("q");
        assertThat(status(single.getRequest("/q"))).isEqualTo(200);
        TestClient two = owner("zq");
        assertThat(two.json(two.getRequest("/api/public/profiles/ZQ")).get("username").asText()).isEqualTo("zq");
        assertThat(suffix).isEmpty();

        MvcResult og = single.getRequest("/api/og/profiles/q.png");
        assertThat(status(og)).isEqualTo(200);
    }

    @Test
    void caseInsensitiveDuplicatesAreRejectedAndStoredLowercase() throws Exception {
        String username = unique("Case");
        TestClient first = owner(username);
        assertThat(first.json(first.getRequest("/api/owner/profile")).get("username").asText())
                .isEqualTo(username.toLowerCase());
        TestClient second = client();
        second.login(unique("dup") + "@example.com", "İkinci");
        MvcResult duplicate = second.postRequest("/api/auth/onboarding", Map.of(
                "username", username.toUpperCase(), "displayName", "İkinci Kişi"));
        assertThat(status(duplicate)).isEqualTo(409);
        assertThat(second.json(duplicate).get("code").asText()).isEqualTo("USERNAME_TAKEN");
    }

    @Test
    void databaseConstraintRejectsUsernamesWithoutLetters() {
        assertThat(jdbc.queryForObject("""
                select pg_get_constraintdef(oid) from pg_constraint where conname = 'ck_profiles_username_format'
                """, String.class)).contains("[A-Za-z]");
    }

    @Test
    void concurrentRegistrationsOfSameUsernameAllowOnlyOne() throws Exception {
        String username = unique("race");
        List<TestClient> clients = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            TestClient client = client();
            client.login(unique("raceuser") + "@example.com", "Yarış");
            clients.add(client);
        }
        List<Callable<MvcResult>> tasks = new ArrayList<>();
        for (TestClient client : clients) {
            tasks.add(() -> client.postRequest("/api/auth/onboarding", Map.of(
                    "username", username, "displayName", "Yarış Kullanıcısı")));
        }
        List<Integer> statuses = concurrently(tasks).stream().map(this::status).toList();
        assertThat(statuses.stream().filter(code -> code == 201).count()).isEqualTo(1);
        assertThat(statuses.stream().filter(code -> code == 409).count()).isEqualTo(5);
    }

    @Test
    void concurrentUsernameUpdatesToSameNameAllowOnlyOne() throws Exception {
        String target = unique("target");
        List<TestClient> owners = List.of(owner(unique("upd")), owner(unique("upd")), owner(unique("upd")));
        List<Callable<MvcResult>> tasks = new ArrayList<>();
        for (TestClient owner : owners) {
            tasks.add(() -> owner.putRequest("/api/owner/profile", Map.of("username", target)));
        }
        List<Integer> statuses = concurrently(tasks).stream().map(this::status).toList();
        assertThat(statuses.stream().filter(code -> code == 200).count()).isEqualTo(1);
        assertThat(statuses).allMatch(code -> code == 200 || code == 409);
        assertThat(jdbc.queryForObject("select count(*) from profiles where username_normalized = ?",
                Integer.class, target)).isEqualTo(1);
    }

    @Test
    void usernameChangeWithoutAvatarKeepsProfileIdentityAndRecords() throws Exception {
        String oldName = unique("old");
        String newName = unique("new");
        TestClient owner = owner(oldName);
        UUID profileId = jdbc.queryForObject("select id from profiles where username_normalized = ?", UUID.class, oldName);
        TestClient sender = client();
        MvcResult conversation = sender.postRequest("/api/public/profiles/" + oldName + "/conversations",
                Map.of("content", "Kullanıcı adı değişiminden önceki mesaj", "acknowledgedPublic", true));
        assertThat(status(conversation)).isEqualTo(201);

        MvcResult changed = owner.putRequest("/api/owner/profile", Map.of("username", newName.toUpperCase()));
        assertThat(status(changed)).as(changed.getResponse().getContentAsString()).isEqualTo(200);
        assertThat(owner.json(changed).get("username").asText()).isEqualTo(newName);
        assertThat(owner.json(changed).get("id").asText()).isEqualTo(profileId.toString());
        assertThat(status(owner.getRequest("/api/public/profiles/" + newName))).isEqualTo(200);
        assertThat(status(owner.getRequest("/api/public/profiles/" + oldName))).isEqualTo(404);
        assertThat(jdbc.queryForObject("select count(*) from conversations where profile_id = ?",
                Integer.class, profileId)).isEqualTo(1);

        MvcResult noop = owner.putRequest("/api/owner/profile", Map.of("username", newName.toUpperCase()));
        assertThat(status(noop)).isEqualTo(200);

        TestClient reuse = owner(oldName);
        JsonNode reused = reuse.json(reuse.getRequest("/api/public/profiles/" + oldName));
        assertThat(reused.get("username").asText()).isEqualTo(oldName);
        assertThat(jdbc.queryForObject("select id from profiles where username_normalized = ?", UUID.class, oldName))
                .isNotEqualTo(profileId);
    }

    @Test
    void takenUsernameReturnsConflict() throws Exception {
        String taken = unique("taken");
        owner(taken);
        TestClient other = owner(unique("other"));
        MvcResult result = other.putRequest("/api/owner/profile", Map.of("username", taken.toUpperCase()));
        assertThat(status(result)).isEqualTo(409);
    }

    @ParameterizedTest
    @ValueSource(strings = {"jpeg", "png", "webp"})
    void supportedImagesAreConvertedToWebpUnderUsernamePrefix(String format) throws Exception {
        String username = unique("img");
        TestClient owner = owner(username);
        MvcResult result = upload(owner, image(format, 900, 450), "original." + format, "application/octet-stream");
        assertThat(status(result)).as(result.getResponse().getContentAsString()).isEqualTo(200);
        String key = avatarKey(username);
        assertThat(key).matches("^users/" + username + "/avatar/[0-9a-f-]{36}\\.webp$");
        byte[] stored = Files.readAllBytes(stored(key));
        assertThat(new String(stored, 0, 4, StandardCharsets.US_ASCII)).isEqualTo("RIFF");
        assertThat(new String(stored, 8, 4, StandardCharsets.US_ASCII)).isEqualTo("WEBP");
        BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(stored));
        assertThat(decoded.getWidth()).isEqualTo(512);
        assertThat(decoded.getHeight()).isEqualTo(256);

        String avatarUrl = owner.json(result).get("avatarUrl").asText();
        assertThat(avatarUrl).startsWith("/api/avatars/");
        MvcResult delivered = client().getRequest(avatarUrl);
        assertThat(status(delivered)).isEqualTo(200);
        assertThat(delivered.getResponse().getContentType()).isEqualTo("image/webp");
        String etag = delivered.getResponse().getHeader("ETag");
        assertThat(etag).isNotBlank();
        assertThat(delivered.getResponse().getHeader("Cache-Control")).contains("immutable");
        MvcResult conditional = client().perform(MockMvcRequestBuilders.get(avatarUrl).header("If-None-Match", etag), null);
        assertThat(status(conditional)).isEqualTo(304);
    }

    @Test
    void oversizedInvalidAndUnsupportedImagesAreRejected() throws Exception {
        TestClient owner = owner(unique("bad"));
        byte[] oversized = new byte[5 * 1024 * 1024 + 1];
        MvcResult tooLarge = upload(owner, oversized, "big.png", "image/png");
        assertThat(status(tooLarge)).isIn(400, 413);

        MvcResult gif = upload(owner, image("gif", 64, 64), "a.png", "image/png");
        assertThat(status(gif)).isEqualTo(400);

        byte[] corrupt = image("png", 64, 64);
        for (int i = 40; i < corrupt.length; i++) {
            corrupt[i] = (byte) 0x7F;
        }
        MvcResult corrupted = upload(owner, corrupt, "broken.png", "image/png");
        assertThat(status(corrupted)).isEqualTo(400);

        MvcResult text = upload(owner, "bu bir görsel değil".getBytes(StandardCharsets.UTF_8), "a.jpg", "image/jpeg");
        assertThat(status(text)).isEqualTo(400);
        assertThat(owner.json(text).get("message").asText()).contains("JPEG, PNG veya WebP");
    }

    @Test
    void exifMetadataIsRemovedAndOrientationApplied() throws Exception {
        String username = unique("exif");
        TestClient owner = owner(username);
        byte[] jpeg = withExifOrientation(image("jpeg", 200, 100), 6);
        Metadata input = ImageMetadataReader.readMetadata(new ByteArrayInputStream(jpeg));
        assertThat(input.getFirstDirectoryOfType(ExifIFD0Directory.class)).isNotNull();

        MvcResult result = upload(owner, jpeg, "photo.jpg", "image/jpeg");
        assertThat(status(result)).as(result.getResponse().getContentAsString()).isEqualTo(200);
        byte[] stored = Files.readAllBytes(stored(avatarKey(username)));
        String raw = new String(stored, StandardCharsets.ISO_8859_1);
        assertThat(raw).doesNotContain("Exif").doesNotContain("GPS");
        Metadata output = ImageMetadataReader.readMetadata(new ByteArrayInputStream(stored));
        assertThat(output.getFirstDirectoryOfType(ExifIFD0Directory.class)).isNull();
        BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(stored));
        assertThat(decoded.getWidth()).isEqualTo(100);
        assertThat(decoded.getHeight()).isEqualTo(200);
    }

    private static byte[] withExifOrientation(byte[] jpeg, int orientation) throws Exception {
        ByteArrayOutputStream exif = new ByteArrayOutputStream();
        byte[] tiff = new byte[]{
                'I', 'I', 42, 0, 8, 0, 0, 0,
                2, 0,
                0x12, 0x01, 3, 0, 1, 0, 0, 0, (byte) orientation, 0, 0, 0,
                0x25, (byte) 0x88, 4, 0, 1, 0, 0, 0, 0, 0, 0, 0,
                0, 0, 0, 0
        };
        byte[] header = "Exif\0\0".getBytes(StandardCharsets.US_ASCII);
        int length = header.length + tiff.length + 2;
        exif.write(0xFF);
        exif.write(0xE1);
        exif.write((length >> 8) & 0xFF);
        exif.write(length & 0xFF);
        exif.write(header);
        exif.write(tiff);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        output.write(jpeg, 0, 2);
        output.write(exif.toByteArray());
        output.write(jpeg, 2, jpeg.length - 2);
        return output.toByteArray();
    }

    @Test
    void replacementDeletesPreviousImageAfterCommitAndInvalidatesOldUrl() throws Exception {
        String username = unique("replace");
        TestClient owner = owner(username);
        MvcResult first = upload(owner, image("png", 100, 100), "a.png", "image/png");
        String firstKey = avatarKey(username);
        String firstUrl = owner.json(first).get("avatarUrl").asText();

        MvcResult second = upload(owner, image("jpeg", 120, 80), "b.jpg", "image/jpeg");
        assertThat(status(second)).isEqualTo(200);
        String secondKey = avatarKey(username);
        assertThat(secondKey).isNotEqualTo(firstKey);
        assertThat(Files.exists(stored(firstKey))).isFalse();
        assertThat(Files.exists(stored(secondKey))).isTrue();
        assertThat(status(client().getRequest(firstUrl))).isEqualTo(404);
        assertThat(status(client().getRequest(owner.json(second).get("avatarUrl").asText()))).isEqualTo(200);
    }

    @Test
    void avatarRemovalAndAccountDeletionRemoveStoredImages() throws Exception {
        String username = unique("remove");
        TestClient owner = owner(username);
        MvcResult uploaded = upload(owner, image("png", 80, 80), "a.png", "image/png");
        String key = avatarKey(username);
        String url = owner.json(uploaded).get("avatarUrl").asText();
        assertThat(status(owner.deleteRequest("/api/auth/avatar"))).isEqualTo(200);
        assertThat(Files.exists(stored(key))).isFalse();
        assertThat(status(client().getRequest(url))).isEqualTo(404);
        assertThat(avatarKey(username)).isNull();

        String account = unique("account");
        TestClient deleted = owner(account);
        MvcResult avatar = upload(deleted, image("png", 80, 80), "a.png", "image/png");
        String accountKey = avatarKey(account);
        String accountUrl = deleted.json(avatar).get("avatarUrl").asText();
        MvcResult deletion = deleted.perform(MockMvcRequestBuilders.delete("/api/auth/account")
                .contentType("application/json")
                .content(mapper.writeValueAsString(Map.of("confirmation", account))), null);
        assertThat(status(deletion)).as(deletion.getResponse().getContentAsString()).isIn(200, 204);
        assertThat(Files.exists(stored(accountKey))).isFalse();
        assertThat(status(client().getRequest(accountUrl))).isEqualTo(404);
    }

    @Test
    void usernameChangeMovesAvatarToNewPrefix() throws Exception {
        String username = unique("move");
        String renamed = unique("moved");
        TestClient owner = owner(username);
        upload(owner, image("png", 90, 60), "a.png", "image/png");
        String oldKey = avatarKey(username);
        UUID profileId = jdbc.queryForObject("select id from profiles where username_normalized = ?", UUID.class, username);

        MvcResult changed = owner.putRequest("/api/owner/profile", Map.of("username", renamed));
        assertThat(status(changed)).as(changed.getResponse().getContentAsString()).isEqualTo(200);
        String newKey = avatarKey(renamed);
        assertThat(newKey).matches("^users/" + renamed + "/avatar/[0-9a-f-]{36}\\.webp$");
        assertThat(Files.exists(stored(newKey))).isTrue();
        assertThat(Files.exists(stored(oldKey))).isFalse();
        assertThat(jdbc.queryForObject("select id from profiles where username_normalized = ?", UUID.class, renamed))
                .isEqualTo(profileId);
        String url = owner.json(changed).get("avatarUrl").asText();
        assertThat(status(client().getRequest(url))).isEqualTo(200);
    }

    @Test
    void uploadFailurePreservesPreviousImage() throws Exception {
        String username = unique("upfail");
        TestClient owner = owner(username);
        MvcResult first = upload(owner, image("png", 80, 80), "a.png", "image/png");
        String previous = avatarKey(username);
        doThrow(new StorageException("yükleme hatası", false, null))
                .when(spiedStorage).upload(anyString(), any(byte[].class), anyString());

        MvcResult failed = upload(owner, image("png", 70, 70), "b.png", "image/png");
        assertThat(status(failed)).isEqualTo(503);
        assertThat(avatarKey(username)).isEqualTo(previous);
        assertThat(Files.exists(stored(previous))).isTrue();
        assertThat(status(client().getRequest(owner.json(first).get("avatarUrl").asText()))).isEqualTo(200);
    }

    @Test
    void copyFailurePreservesUsernameAndImage() throws Exception {
        String username = unique("copyfail");
        String renamed = unique("copynew");
        TestClient owner = owner(username);
        upload(owner, image("png", 80, 80), "a.png", "image/png");
        String previous = avatarKey(username);
        doThrow(new StorageException("kopyalama hatası", false, null))
                .when(spiedStorage).copy(anyString(), anyString());

        MvcResult failed = owner.putRequest("/api/owner/profile", Map.of("username", renamed));
        assertThat(status(failed)).isEqualTo(503);
        assertThat(avatarKey(username)).isEqualTo(previous);
        assertThat(Files.exists(stored(previous))).isTrue();
        assertThat(jdbc.queryForObject("select count(*) from profiles where username_normalized = ?",
                Integer.class, renamed)).isZero();
    }

    @Test
    void databaseFailureAfterUploadCleansNewImageAndKeepsPrevious() throws Exception {
        String username = unique("dbfail");
        TestClient owner = owner(username);
        upload(owner, image("png", 80, 80), "a.png", "image/png");
        String previous = avatarKey(username);
        jdbc.execute("""
                create function fail_avatar_update() returns trigger as $$
                begin
                    if new.username_normalized = '%s' and new.avatar_object_key is distinct from old.avatar_object_key
                       and new.avatar_object_key is not null then
                        raise exception 'simulated database failure';
                    end if;
                    return new;
                end;
                $$ language plpgsql
                """.formatted(username));
        jdbc.execute("""
                create trigger fail_avatar_update before update on profiles
                for each row execute function fail_avatar_update()
                """);

        List<String> uploadedKeys = new ArrayList<>();
        doAnswer(invocation -> {
            uploadedKeys.add(invocation.getArgument(0));
            return invocation.callRealMethod();
        }).when(spiedStorage).upload(anyString(), any(byte[].class), anyString());

        MvcResult failed = upload(owner, image("png", 70, 70), "b.png", "image/png");
        assertThat(status(failed)).isGreaterThanOrEqualTo(400);
        assertThat(avatarKey(username)).isEqualTo(previous);
        assertThat(Files.exists(stored(previous))).isTrue();
        assertThat(uploadedKeys).hasSize(1);
        assertThat(Files.exists(stored(uploadedKeys.get(0)))).isFalse();
    }

    @Test
    void failedDeletionIsRetriedAndActiveObjectsAreNeverDeleted() throws Exception {
        String username = unique("retry");
        TestClient owner = owner(username);
        upload(owner, image("png", 80, 80), "a.png", "image/png");
        String previous = avatarKey(username);

        AtomicBoolean fail = new AtomicBoolean(true);
        doAnswer(invocation -> {
            String key = invocation.getArgument(0);
            if (fail.get() && key.equals(previous)) {
                throw new StorageException("silme hatası", false, null);
            }
            return invocation.callRealMethod();
        }).when(spiedStorage).delete(anyString());

        assertThat(status(upload(owner, image("png", 70, 70), "b.png", "image/png"))).isEqualTo(200);
        String current = avatarKey(username);
        assertThat(Files.exists(stored(previous))).isTrue();
        assertThat(jdbc.queryForObject("""
                select status from storage_objects where object_key = ? and storage_type = 'filesystem'
                """, String.class, previous)).isEqualTo("DELETE_PENDING");

        fail.set(false);
        jdbc.update("update storage_objects set next_attempt_at = now() - interval '1 minute' where object_key = ?", previous);
        cleanup.retryPendingCleanup();
        assertThat(Files.exists(stored(previous))).isFalse();

        cleanup.queueDeletion(UUID.randomUUID(), current, "filesystem");
        assertThat(Files.exists(stored(current))).isTrue();
        assertThat(avatarKey(username)).isEqualTo(current);
    }

    @Test
    void concurrentAvatarUploadsLeaveOnlyTheActiveImage() throws Exception {
        String username = unique("concurrent");
        TestClient owner = owner(username);
        List<Callable<MvcResult>> tasks = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            byte[] content = image("png", 60 + i, 60);
            tasks.add(() -> upload(owner, content, "a.png", "image/png"));
        }
        concurrently(tasks);
        String active = avatarKey(username);
        Path directory = UPLOADS.resolve("users").resolve(username).resolve("avatar");
        try (var files = Files.list(directory)) {
            List<String> remaining = files.map(path -> "users/" + username + "/avatar/" + path.getFileName()).toList();
            assertThat(remaining).containsExactly(active);
        }
    }

    @Test
    void usernameChangeDuringAvatarUploadDoesNotOverwriteNewState() throws Exception {
        String username = unique("during");
        String renamed = unique("duringnew");
        TestClient owner = owner(username);
        CountDownLatch uploading = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        doAnswer(invocation -> {
            uploading.countDown();
            release.await(20, TimeUnit.SECONDS);
            return invocation.callRealMethod();
        }).when(spiedStorage).upload(anyString(), any(byte[].class), anyString());

        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<MvcResult> upload = pool.submit(() -> upload(owner, image("png", 80, 80), "a.png", "image/png"));
            assertThat(uploading.await(20, TimeUnit.SECONDS)).isTrue();
            MvcResult renamedResult = owner.putRequest("/api/owner/profile", Map.of("username", renamed));
            assertThat(status(renamedResult)).isEqualTo(200);
            release.countDown();
            MvcResult uploadResult = upload.get(30, TimeUnit.SECONDS);
            assertThat(status(uploadResult)).isEqualTo(409);
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
        assertThat(avatarKey(renamed)).isNull();
        Path oldDirectory = UPLOADS.resolve("users").resolve(username).resolve("avatar");
        if (Files.isDirectory(oldDirectory)) {
            try (var files = Files.list(oldDirectory)) {
                assertThat(files.filter(path -> path.toString().endsWith(".webp")).count()).isZero();
            }
        }
    }

    @Test
    void storageOperationsRunOutsideDatabaseTransactions() throws Exception {
        String username = unique("tx");
        TestClient owner = owner(username);
        AtomicBoolean transactionDuringUpload = new AtomicBoolean(false);
        doAnswer(invocation -> {
            if (TransactionSynchronizationManager.isActualTransactionActive()) {
                transactionDuringUpload.set(true);
            }
            return invocation.callRealMethod();
        }).when(spiedStorage).upload(anyString(), any(byte[].class), anyString());
        assertThat(status(upload(owner, image("png", 80, 80), "a.png", "image/png"))).isEqualTo(200);
        assertThat(transactionDuringUpload).isFalse();
        assertThat(realStorage).isInstanceOf(FileSystemStorageService.class);
    }

    @Test
    void delayedCleanupOfDeletedAccountDoesNotDeleteAnotherUsersImage() throws Exception {
        String released = unique("released");
        TestClient first = owner(released);
        upload(first, image("png", 80, 80), "a.png", "image/png");
        String firstKey = avatarKey(released);
        UUID firstProfile = jdbc.queryForObject("select id from profiles where username_normalized = ?", UUID.class, released);

        jdbc.update("""
                insert into storage_objects (id, profile_id, object_key, storage_type, status, attempts, next_attempt_at, created_at, updated_at)
                values (?, ?, ?, 'filesystem', 'DELETE_PENDING', 0, now(), now(), now())
                on conflict (storage_type, object_key) do update set status = 'DELETE_PENDING'
                """, UUID.randomUUID(), firstProfile, firstKey);

        MvcResult deletion = first.perform(MockMvcRequestBuilders.delete("/api/auth/account")
                .contentType("application/json")
                .content(mapper.writeValueAsString(Map.of("confirmation", released))), null);
        assertThat(status(deletion)).isIn(200, 204);

        TestClient second = owner(released);
        upload(second, image("png", 80, 80), "b.png", "image/png");
        String secondKey = avatarKey(released);
        assertThat(secondKey).isNotEqualTo(firstKey);

        cleanup.queueDeletion(firstProfile, firstKey, "filesystem");
        cleanup.retryPendingCleanup();
        assertThat(Files.exists(stored(firstKey))).isFalse();
        assertThat(Files.exists(stored(secondKey))).isTrue();
        assertThat(avatarKey(released)).isEqualTo(secondKey);
    }

    @Test
    void legacyAvatarReferencesRemainAvailableThroughApplicationEndpoint() throws Exception {
        String username = unique("legacy");
        owner(username);
        UUID profileId = jdbc.queryForObject("select id from profiles where username_normalized = ?", UUID.class, username);
        String filename = profileId + "-abcd1234.png";
        Path legacy = UPLOADS.resolve("avatars").resolve(filename);
        Files.createDirectories(legacy.getParent());
        Files.write(legacy, image("png", 64, 64));
        UUID version = UUID.randomUUID();
        jdbc.update("""
                update profiles set avatar_url = ?, avatar_source = 'UPLOAD', avatar_object_key = ?,
                    avatar_storage = 'legacy', avatar_version = ? where id = ?
                """, "/uploads/avatars/" + filename, filename, version, profileId);

        JsonNode profile = client().json(client().getRequest("/api/public/profiles/" + username));
        String url = profile.get("avatarUrl").asText();
        assertThat(url).isEqualTo("/api/avatars/" + profileId + "/" + version);
        MvcResult delivered = client().getRequest(url);
        assertThat(status(delivered)).isEqualTo(200);
        assertThat(delivered.getResponse().getContentType()).isEqualTo("image/png");
        assertThat(status(client().getRequest("/uploads/avatars/" + filename))).isEqualTo(404);

        String renamed = unique("legacynew");
        TestClient owner = client();
        owner.login(jdbc.queryForObject("""
                select u.email from users u join profiles p on p.user_id = u.id where p.id = ?
                """, String.class, profileId), "Eski");
        MvcResult changed = owner.putRequest("/api/owner/profile", Map.of("username", renamed));
        assertThat(status(changed)).as(changed.getResponse().getContentAsString()).isEqualTo(200);
        String migrated = avatarKey(renamed);
        assertThat(migrated).matches("^users/" + renamed + "/avatar/[0-9a-f-]{36}\\.webp$");
        assertThat(jdbc.queryForObject("select avatar_storage from profiles where id = ?", String.class, profileId))
                .isEqualTo("filesystem");
        assertThat(Files.exists(stored(migrated))).isTrue();
        assertThat(Files.exists(legacy)).isFalse();
    }

    @Test
    void missingAvatarVersionReturnsNotFound() throws Exception {
        String username = unique("missing");
        owner(username);
        UUID profileId = jdbc.queryForObject("select id from profiles where username_normalized = ?", UUID.class, username);
        assertThat(status(client().getRequest("/api/avatars/" + profileId + "/" + UUID.randomUUID()))).isEqualTo(404);
        assertThat(status(client().getRequest("/api/avatars/gecersiz/gecersiz"))).isEqualTo(404);
    }

    private List<MvcResult> concurrently(List<Callable<MvcResult>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<MvcResult>> futures = new ArrayList<>();
            for (Callable<MvcResult> task : tasks) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<MvcResult> results = new ArrayList<>();
            for (Future<MvcResult> future : futures) {
                results.add(future.get(60, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }
}
