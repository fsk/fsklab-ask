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
        String pinnedFlag = pinned ? "1" : "0";
        String raw = pinnedFlag + "|" + time.toEpochMilli() + "|" + time.getNano() + "|" + id;
        byte[] bytes = raw.getBytes(StandardCharsets.UTF_8);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public static Cursor decode(String cursor) {
        if (cursor == null || cursor.isBlank()) {
            return null;
        }
        try {
            byte[] decoded = Base64.getUrlDecoder().decode(cursor);
            String raw = new String(decoded, StandardCharsets.UTF_8);
            String[] parts = raw.split("\\|");
            if (parts.length != 4) {
                throw new IllegalArgumentException("cursor");
            }
            long epochMillis = Long.parseLong(parts[1]);
            long nanosWithinSecond = Long.parseLong(parts[2]);
            Instant time = Instant.ofEpochMilli(epochMillis).plusNanos(nanosWithinSecond % 1_000_000L);
            boolean pinned = "1".equals(parts[0]);
            UUID id = UUID.fromString(parts[3]);
            return new Cursor(pinned, time, id);
        } catch (RuntimeException ex) {
            throw ApiException.badRequest("INVALID_CURSOR", "Sayfalama bilgisi geçersiz.");
        }
    }
}
