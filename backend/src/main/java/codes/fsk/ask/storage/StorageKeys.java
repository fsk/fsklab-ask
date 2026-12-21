package codes.fsk.ask.storage;

import java.util.UUID;
import java.util.regex.Pattern;

public final class StorageKeys {

    private static final Pattern AVATAR_KEY = Pattern.compile(
            "^users/[a-z0-9_]{1,30}/avatar/[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.webp$");
    private static final Pattern LEGACY_KEY = Pattern.compile("^[A-Za-z0-9._-]+$");

    private StorageKeys() {}

    public static String avatarKey(String normalizedUsername) {
        return "users/" + normalizedUsername + "/avatar/" + UUID.randomUUID() + ".webp";
    }

    public static boolean validAvatarKey(String key) {
        return key != null && AVATAR_KEY.matcher(key).matches();
    }

    public static boolean validLegacyKey(String key) {
        return key != null && LEGACY_KEY.matcher(key).matches() && !key.contains("..");
    }
}
