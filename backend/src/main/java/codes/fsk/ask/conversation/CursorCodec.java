package codes.fsk.ask.conversation;

import codes.fsk.ask.common.ApiException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

public final class CursorCodec {

    public record Cursor(boolean pinned, Instant time, UUID id) {}

    private CursorCodec() {}

    public static String encode(boolean pinned, Instant time, UUID id) {
        String raw = (pinned ? "1" : "0") + "|" + time.toEpochMilli() + "|" + time.getNano() + "|" + id;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    public static Cursor decode(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        try {
            String raw = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            String[] parts = raw.split("\\|");
            if (parts.length != 4) {
                throw new IllegalArgumentException("cursor");
            }
            long nanosWithinSecond = Long.parseLong(parts[2]);
            Instant time = Instant.ofEpochMilli(Long.parseLong(parts[1])).plusNanos(nanosWithinSecond % 1_000_000L);
            return new Cursor("1".equals(parts[0]), time, UUID.fromString(parts[3]));
        } catch (RuntimeException ex) {
            throw ApiException.badRequest("INVALID_CURSOR", "Sayfalama bilgisi geçersiz.");
        }
    }
}
