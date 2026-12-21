package codes.fsk.ask.profile;

import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

public final class UsernamePolicy {

    private static final Pattern FORMAT = Pattern.compile("^[A-Za-z0-9_]{1,30}$");
    private static final Pattern LETTER = Pattern.compile("[A-Za-z]");
    private static final Pattern WHITESPACE = Pattern.compile("\\s");

    public static final Set<String> RESERVED = Set.of(
            "api", "admin", "administrator", "login", "logout", "oauth2", "oauth", "dashboard", "panel",
            "settings", "ayarlar", "inbox", "gelen", "gelen-kutum", "onboarding", "baslangic", "giris",
            "about", "hakkinda", "privacy", "terms", "gizlilik", "kosullar", "share", "paylas",
            "conversation", "conversations", "konusma", "static", "assets", "health", "actuator",
            "search", "ara", "notifications", "bildirimler", "moderation", "moderasyon", "rapor",
            "report", "reports", "favicon", "robots", "sitemap", "www", "ask", "help",
            "support", "destek", "null", "undefined", "me", "auth", "signup", "register", "kayit",
            "profile", "profil", "anonim", "anonymous", "uploads", "upload", "og", "fonts",
            "user", "users", "root", "system", "security", "iletisim", "contact",
            "istatistikler", "stats", "hesap", "account", "home", "index", "error", "404", "500",
            "manifest", "sw", "service-worker", "public", "new", "yeni", "explore", "kesfet",
            "avatars"
    );

    private UsernamePolicy() {}

    public static String normalize(String username) {
        return username == null ? "" : username.toLowerCase(Locale.ROOT);
    }

    public static boolean validFormat(String username) {
        return username != null
                && FORMAT.matcher(username).matches()
                && LETTER.matcher(username).find();
    }

    public static boolean reserved(String username) {
        return RESERVED.contains(normalize(username));
    }

    public static String validationError(String username) {
        if (username == null || username.isEmpty()) {
            return "Kullanıcı adı gerekli.";
        }
        if (username.length() > 30) {
            return "Kullanıcı adı en fazla 30 karakter olabilir.";
        }
        if (WHITESPACE.matcher(username).find()) {
            return "Kullanıcı adı boşluk içeremez.";
        }
        if (!FORMAT.matcher(username).matches()) {
            return "Kullanıcı adı yalnızca harf, rakam ve alt çizgi içerebilir.";
        }
        if (!LETTER.matcher(username).find()) {
            return "Kullanıcı adı en az bir harf içermelidir.";
        }
        if (reserved(username)) {
            return "Bu kullanıcı adı kullanılamaz.";
        }
        return null;
    }
}
