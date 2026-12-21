package codes.fsk.ask.profile;

import codes.fsk.ask.common.ApiException;
import codes.fsk.ask.storage.StorageException;
import codes.fsk.ask.storage.StorageRegistry;
import codes.fsk.ask.storage.StorageService;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

@RestController
@RequiredArgsConstructor
public class AvatarController {

    private final ProfileRepository profiles;
    private final StorageRegistry storage;

    @GetMapping("/api/avatars/{profileId}/{imageVersion}")
    public ResponseEntity<StreamingResponseBody> avatar(
            @PathVariable String profileId,
            @PathVariable String imageVersion,
            @RequestHeader(name = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) {
        UUID id = parseUuid(profileId);
        UUID version = parseUuid(imageVersion);
        Profile profile = profiles.findById(id)
                .orElseThrow(() -> ApiException.notFound("Profil fotoğrafı bulunamadı."));
        boolean current = profile.getAvatarObjectKey() != null
                && profile.getAvatarStorage() != null
                && version.equals(profile.getAvatarVersion());
        if (!current) {
            throw ApiException.notFound("Profil fotoğrafı bulunamadı.");
        }
        String etag = "\"" + version + "\"";
        CacheControl cache = CacheControl.maxAge(365, TimeUnit.DAYS).cachePublic().immutable();
        boolean unchanged = ifNoneMatch != null && (ifNoneMatch.contains(etag) || "*".equals(ifNoneMatch.trim()));
        if (unchanged) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED)
                    .eTag(etag)
                    .cacheControl(cache)
                    .build();
        }

        StorageService source = storage.forType(profile.getAvatarStorage());
        StorageService.StoredObject object;
        try {
            object = source.download(profile.getAvatarObjectKey());
        } catch (StorageException ex) {
            if (ex.isNotFound()) {
                throw ApiException.notFound("Profil fotoğrafı bulunamadı.");
            }
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "STORAGE_UNAVAILABLE",
                    "Profil fotoğrafı şu anda yüklenemedi.");
        }
        String contentType = contentType(profile.getAvatarObjectKey(), object.contentType());
        StreamingResponseBody body = output -> {
            try (object; var input = object.content()) {
                input.transferTo(output);
            }
        };
        ResponseEntity.BodyBuilder response = ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(contentType))
                .eTag(etag)
                .cacheControl(cache)
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Disposition", "inline");
        if (object.contentLength() >= 0) {
            response.contentLength(object.contentLength());
        }
        return response.body(body);
    }

    private static UUID parseUuid(String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException ex) {
            throw ApiException.notFound("Profil fotoğrafı bulunamadı.");
        }
    }

    private static String contentType(String key, String stored) {
        String lower = key.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".webp")) {
            return "image/webp";
        }
        if (lower.endsWith(".png")) {
            return "image/png";
        }
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) {
            return "image/jpeg";
        }
        if (lower.endsWith(".gif")) {
            return "image/gif";
        }
        if (stored != null && stored.startsWith("image/")) {
            return stored;
        }
        return "application/octet-stream";
    }
}
