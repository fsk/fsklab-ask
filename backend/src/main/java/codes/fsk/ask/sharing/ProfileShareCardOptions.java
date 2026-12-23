package codes.fsk.ask.sharing;

import java.util.List;
import java.util.Locale;

public final class ProfileShareCardOptions {

    public static final String DESIGN_VERSION = "3";

    public enum Theme {
        MIDNIGHT("midnight"),
        AURORA("aurora"),
        MINIMAL("minimal");

        private final String id;

        Theme(String id) {
            this.id = id;
        }

        public String id() {
            return id;
        }

        public static Theme parse(String value) {
            if (value == null) {
                return MIDNIGHT;
            }
            String normalized = value.trim().toLowerCase(Locale.ROOT);
            for (Theme theme : values()) {
                if (theme.id.equals(normalized)) {
                    return theme;
                }
            }
            return MIDNIGHT;
        }
    }

    public record Title(String id, String text, List<String> lines, float size) {}

    public static final List<Title> TITLES = List.of(
            new Title("1", "Bana anonim bir soru sor.", List.of("Bana anonim", "bir soru sor."), 82f),
            new Title("2", "Hakkımda neyi merak ediyorsun?", List.of("Hakkımda neyi", "merak ediyorsun?"), 76f),
            new Title("3", "Anonimsin. Hadi sor!", List.of("Anonimsin.", "Hadi sor!"), 86f),
            new Title("4", "Bana söyleyemediğin ne var?", List.of("Bana söyleyemediğin", "ne var?"), 74f),
            new Title("5", "Bir soru hakkın olsaydı ne sorardın?", List.of("Bir soru hakkın olsaydı", "ne sorardın?"), 70f),
            new Title("6", "Çekinmeden sorabilirsin.", List.of("Çekinmeden", "sorabilirsin."), 82f),
            new Title("7", "Hadi biraz sohbet edelim.", List.of("Hadi biraz", "sohbet edelim."), 82f)
    );

    public record Selection(Theme theme, Title title) {
        public String query() {
            return "theme=" + theme.id() + "&title=" + title.id();
        }
    }

    private ProfileShareCardOptions() {
    }

    public static Selection parse(String theme, String title) {
        return new Selection(Theme.parse(theme), title(title));
    }

    public static Title title(String value) {
        if (value != null) {
            String normalized = value.trim();
            for (Title title : TITLES) {
                if (title.id().equals(normalized)) {
                    return title;
                }
            }
        }
        return TITLES.get(0);
    }
}
