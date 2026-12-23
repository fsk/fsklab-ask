package codes.fsk.ask.sharing;

import codes.fsk.ask.sharing.ProfileShareCardOptions.Selection;
import codes.fsk.ask.sharing.ProfileShareCardOptions.Theme;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.LinearGradientPaint;
import java.awt.MultipleGradientPaint;
import java.awt.Paint;
import java.awt.RadialGradientPaint;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Point2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import javax.imageio.ImageIO;
import org.springframework.stereotype.Component;

@Component
public class ProfileShareCardRenderer {

    public static final int WIDTH = 1200;
    public static final int HEIGHT = 630;
    private static final int SCALE = 2;
    private static final Color BRAND = new Color(0xD9, 0x4F, 0x38);
    private static final String HELPER = "Kimliğini söylemeden sor. Soru doğrudan ulaşır.";

    private final Font sansRegular;
    private final Font sansBold;
    private final Font serifBold;
    private final Path2D logoMark = logoMark();

    public ProfileShareCardRenderer() {
        sansRegular = load("/fonts/NotoSans-R.ttf", Font.SANS_SERIF);
        sansBold = load("/fonts/NotoSans-B.ttf", Font.SANS_SERIF);
        serifBold = load("/fonts/NotoSerif-B.ttf", Font.SERIF);
    }

    public byte[] renderConversation(String username, String displayName, String conversationUrl, String question,
                                       String answer, BufferedImage avatar, Theme theme) {
        BufferedImage canvas = new BufferedImage(WIDTH * SCALE, HEIGHT * SCALE, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = canvas.createGraphics();
        try {
            g.scale(SCALE, SCALE);
            hints(g);
            String handle = "@" + username;
            switch (theme) {
                case AURORA -> conversationAurora(g, handle, displayName, conversationUrl, question, answer, avatar);
                case MINIMAL -> conversationMinimal(g, handle, displayName, conversationUrl, question, answer, avatar);
                case MIDNIGHT -> conversationMidnight(g, handle, displayName, conversationUrl, question, answer, avatar);
            }
        } finally {
            g.dispose();
        }
        return encode(canvas);
    }

    private void hints(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    }

    private byte[] encode(BufferedImage canvas) {
        BufferedImage output = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        Graphics2D down = output.createGraphics();
        try {
            down.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            down.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            down.drawImage(canvas, 0, 0, WIDTH, HEIGHT, null);
        } finally {
            down.dispose();
        }
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            ImageIO.write(output, "png", bytes);
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Paylaşım kartı oluşturulamadı", e);
        }
    }

    private void conversationMidnight(Graphics2D g, String handle, String displayName, String address, String question,
                                      String answer, BufferedImage avatar) {
        g.setPaint(new LinearGradientPaint(0, 0, WIDTH, HEIGHT,
                new float[] {0f, 0.55f, 1f},
                new Color[] {new Color(0x0B0B0E), new Color(0x141318), new Color(0x1C1A22)}));
        g.fillRect(0, 0, WIDTH, HEIGHT);
        glow(g, 1080, 40, 480, new Color(139, 92, 246, 88));
        glow(g, 60, 640, 380, new Color(91, 61, 180, 40));
        g.setColor(new Color(255, 255, 255, 18));
        g.fillRect(0, 0, 8, HEIGHT);
        g.setFont(serifBold.deriveFont(300f));
        g.setColor(new Color(196, 181, 253, 16));
        g.drawString("?", 980, 560);

        drawLogo(g, 64, 40, 46);
        g.setFont(sansBold.deriveFont(24f));
        g.setColor(Color.WHITE);
        g.drawString("ask", 124, 72);
        g.setFont(sansRegular.deriveFont(20f));
        g.setColor(new Color(0xA8A3B3));
        drawRight(g, "ask.fsk.codes", 1136, 70);

        conversationBody(g, handle, displayName, address, question, answer, avatar,
                new Color(0x1D1B24), new Color(255, 255, 255, 28), new Color(0xC4B5FD),
                Color.WHITE, new Color(0xE7E2F0), new Color(0xA8A3B3),
                new Color(0x2A2633), Color.WHITE, new Color(167, 139, 250, 150),
                Color.WHITE, new Color(0xD9D3E6));
    }

    private void conversationAurora(Graphics2D g, String handle, String displayName, String address, String question,
                                    String answer, BufferedImage avatar) {
        g.setPaint(new LinearGradientPaint(0, 0, WIDTH, HEIGHT,
                new float[] {0f, 0.48f, 1f},
                new Color[] {new Color(0x0B1433), new Color(0x24164F), new Color(0x3A1D68)}));
        g.fillRect(0, 0, WIDTH, HEIGHT);
        glow(g, 1040, 120, 420, new Color(124, 92, 255, 110));
        glow(g, 140, 60, 340, new Color(56, 189, 248, 52));
        glow(g, 700, 640, 400, new Color(192, 132, 252, 64));
        decorativeQuestion(g, 1040, 210, 180, new Color(255, 255, 255, 18), -10);
        decorativeQuestion(g, 1080, 600, 140, new Color(196, 181, 253, 22), 12);

        drawLogo(g, 64, 40, 46);
        g.setFont(sansBold.deriveFont(24f));
        g.setColor(Color.WHITE);
        g.drawString("ask", 124, 72);
        g.setFont(sansRegular.deriveFont(20f));
        g.setColor(new Color(0xD8D0F0));
        drawRight(g, "ask.fsk.codes", 1136, 70);

        conversationBody(g, handle, displayName, address, question, answer, avatar,
                new Color(255, 255, 255, 22), new Color(255, 255, 255, 40), new Color(0xDDD6FE),
                Color.WHITE, new Color(0xF3EEFF), new Color(0xCFC6EA),
                new Color(0x3B2A72), Color.WHITE, new Color(255, 255, 255, 90),
                Color.WHITE, new Color(0xE4DCF8));
    }

    private void conversationMinimal(Graphics2D g, String handle, String displayName, String address, String question,
                                     String answer, BufferedImage avatar) {
        g.setColor(new Color(0xF6F1E8));
        g.fillRect(0, 0, WIDTH, HEIGHT);
        g.setColor(BRAND);
        g.fillRect(0, 0, 14, HEIGHT);
        g.setFont(serifBold.deriveFont(280f));
        g.setColor(new Color(217, 79, 56, 18));
        g.drawString("?", 1000, 560);

        drawLogo(g, 64, 40, 46);
        g.setFont(sansBold.deriveFont(24f));
        g.setColor(new Color(0x1E1A17));
        g.drawString("ask", 124, 72);
        g.setFont(sansRegular.deriveFont(20f));
        g.setColor(new Color(0x6F665E));
        drawRight(g, "ask.fsk.codes", 1136, 70);

        conversationBody(g, handle, displayName, address, question, answer, avatar,
                new Color(0xFFFCF8), new Color(0xE4D8C6), BRAND,
                new Color(0x1E1A17), new Color(0x1E1A17), new Color(0x6F665E),
                new Color(0x1E1A17), new Color(0xFFFCF8), BRAND,
                new Color(0x1E1A17), new Color(0x3A332C));
    }

    private void conversationBody(Graphics2D g, String handle, String displayName, String address, String question,
                                  String answer, BufferedImage avatar, Color card, Color cardBorder, Color label,
                                  Color questionColor, Color answerColor, Color muted, Color avatarFill,
                                  Color initialsColor, Color ring, Color ink, Color addressColor) {
        RoundRectangle2D.Float questionCard = new RoundRectangle2D.Float(64, 112, 1072, 196, 28, 28);
        g.setColor(card);
        g.fill(questionCard);
        g.setColor(cardBorder);
        g.setStroke(new BasicStroke(1.5f));
        g.draw(questionCard);

        g.setFont(sansBold.deriveFont(18f));
        g.setColor(label);
        g.drawString("ANONİM SORU", 96, 150);
        drawBlock(g, question, sansRegular, 32f, 24f, 96, 192, 1008, 3, 1.25f, questionColor);

        drawAvatar(g, 64, 338, 64, avatar, displayName, avatarFill, initialsColor, ring);
        drawHandle(g, handle, 146, 366, 700, ink, 26f);
        g.setFont(sansRegular.deriveFont(18f));
        g.setColor(muted);
        g.drawString(answer == null || answer.isBlank() ? "Cevap bekleniyor" : "Cevapladı", 146, 392);

        if (answer != null && !answer.isBlank()) {
            drawBlock(g, answer, serifBold, 34f, 24f, 64, 448, 1072, 3, 1.18f, answerColor);
        } else {
            g.setFont(serifBold.deriveFont(34f));
            g.setColor(muted);
            g.drawString("Bu soru henüz cevaplanmadı.", 64, 450);
        }

        g.setFont(fit(g, sansBold, address, 22f, 16f, 1000));
        float addressWidth = Math.min(1072, g.getFontMetrics().stringWidth(address) + 48);
        drawPill(g, 64, 556, addressWidth, 46, card, cardBorder);
        drawAddress(g, address, 88, 586, addressWidth - 48, addressColor, 22f, true);
    }

    private void drawBlock(Graphics2D g, String text, Font base, float size, float min, float x, float baseline,
                           float maxWidth, int maxLines, float lineRatio, Color color) {
        String source = text == null ? "" : text.replace('\r', ' ').replace('\n', ' ');
        String normalized = displayable(base, source).replaceAll("\\s+", " ").trim();
        if (normalized.isEmpty() && !source.isBlank()) {
            normalized = "…";
        }
        float current = size;
        g.setFont(base.deriveFont(current));
        java.util.List<String> lines = wrapBlock(g, normalized, maxWidth);
        while (current > min && lines.size() > maxLines) {
            current -= 2f;
            g.setFont(base.deriveFont(current));
            lines = wrapBlock(g, normalized, maxWidth);
        }
        if (lines.size() > maxLines) {
            lines = new java.util.ArrayList<>(lines.subList(0, maxLines));
            int last = lines.size() - 1;
            String suffix = " … Devamını oku";
            String line = lines.get(last);
            FontMetrics metrics = g.getFontMetrics();
            while (!line.isEmpty() && metrics.stringWidth(line + suffix) > maxWidth) {
                int cut = line.offsetByCodePoints(line.length(), -1);
                line = line.substring(0, cut).stripTrailing();
            }
            lines.set(last, line + suffix);
        }
        g.setColor(color);
        float y = baseline;
        for (String line : lines) {
            g.drawString(line, x, y);
            y += current * lineRatio;
        }
    }

    private String displayable(Font font, String text) {
        StringBuilder result = new StringBuilder();
        text.codePoints().forEach((codePoint) -> {
            if (Character.isWhitespace(codePoint) || font.canDisplay(codePoint)) {
                result.appendCodePoint(codePoint);
            }
        });
        return result.toString();
    }

    private java.util.List<String> wrapBlock(Graphics2D g, String text, float maxWidth) {
        java.util.List<String> lines = new java.util.ArrayList<>();
        if (text.isEmpty()) {
            return lines;
        }
        FontMetrics metrics = g.getFontMetrics();
        StringBuilder current = new StringBuilder();
        for (String word : text.split(" ")) {
            String candidate = current.isEmpty() ? word : current + " " + word;
            if (metrics.stringWidth(candidate) <= maxWidth) {
                current.setLength(0);
                current.append(candidate);
                continue;
            }
            if (!current.isEmpty()) {
                lines.add(current.toString());
                current.setLength(0);
            }
            String rest = word;
            while (metrics.stringWidth(rest) > maxWidth && rest.codePointCount(0, rest.length()) > 1) {
                int cut = rest.length();
                while (cut > 1 && metrics.stringWidth(rest.substring(0, cut)) > maxWidth) {
                    cut = rest.offsetByCodePoints(cut, -1);
                }
                lines.add(rest.substring(0, cut));
                rest = rest.substring(cut);
            }
            current.append(rest);
        }
        if (!current.isEmpty()) {
            lines.add(current.toString());
        }
        return lines;
    }

    public byte[] render(String username, String displayName, String profileUrl, BufferedImage avatar, Selection selection) {
        BufferedImage canvas = new BufferedImage(WIDTH * SCALE, HEIGHT * SCALE, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = canvas.createGraphics();
        try {
            g.scale(SCALE, SCALE);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            String handle = "@" + username;
            String address = profileUrl;
            switch (selection.theme()) {
                case AURORA -> aurora(g, handle, displayName, address, avatar, selection);
                case MINIMAL -> minimal(g, handle, displayName, address, avatar, selection);
                case MIDNIGHT -> midnight(g, handle, displayName, address, avatar, selection);
            }
        } finally {
            g.dispose();
        }

        BufferedImage output = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        Graphics2D down = output.createGraphics();
        try {
            down.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            down.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            down.drawImage(canvas, 0, 0, WIDTH, HEIGHT, null);
        } finally {
            down.dispose();
        }
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            ImageIO.write(output, "png", bytes);
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Paylaşım kartı oluşturulamadı", e);
        }
    }

    private void midnight(Graphics2D g, String handle, String displayName, String address, BufferedImage avatar, Selection selection) {
        g.setPaint(new LinearGradientPaint(0, 0, WIDTH, HEIGHT,
                new float[] {0f, 0.55f, 1f},
                new Color[] {new Color(0x0B0B0E), new Color(0x141318), new Color(0x1C1A22)}));
        g.fillRect(0, 0, WIDTH, HEIGHT);

        glow(g, 1040, 80, 520, new Color(139, 92, 246, 92));
        glow(g, 80, 620, 420, new Color(91, 61, 180, 46));

        g.setColor(new Color(255, 255, 255, 16));
        g.setStroke(new BasicStroke(1.5f));
        g.draw(new Ellipse2D.Float(790, 70, 460, 460));
        g.draw(new Ellipse2D.Float(850, 130, 340, 340));
        g.setFont(serifBold.deriveFont(430f));
        g.setColor(new Color(196, 181, 253, 22));
        g.drawString("?", 860, 470);

        g.setColor(new Color(255, 255, 255, 18));
        g.fillRect(0, 0, 8, HEIGHT);

        drawLogo(g, 72, 58, 54);
        g.setFont(sansBold.deriveFont(28f));
        g.setColor(Color.WHITE);
        g.drawString("ask", 140, 96);
        g.setFont(sansRegular.deriveFont(22f));
        g.setColor(new Color(0xA8A3B3));
        drawRight(g, "ask.fsk.codes", 1128, 94);

        drawHeadline(g, selection, 72, 228, 760, Color.WHITE);
        g.setFont(sansRegular.deriveFont(26f));
        g.setColor(new Color(0xC4BFD0));
        g.drawString(HELPER, 74, 430);

        drawAvatar(g, 72, 470, 92, avatar, displayName, new Color(0x2A2633), Color.WHITE, new Color(167, 139, 250, 150));
        drawHandle(g, handle, 184, 510, 520, Color.WHITE, 32f);
        g.setFont(fit(g, sansBold, address, 24f, 18f, 900));
        float addressWidth = Math.min(980, g.getFontMetrics().stringWidth(address) + 56);
        drawPill(g, 184, 528, addressWidth, 52, new Color(255, 255, 255, 16), new Color(196, 181, 253, 55));
        drawAddress(g, address, 212, 562, addressWidth - 56, new Color(0xF4F0FA), 24f, true);
    }

    private void aurora(Graphics2D g, String handle, String displayName, String address, BufferedImage avatar, Selection selection) {
        g.setPaint(new LinearGradientPaint(0, 0, WIDTH, HEIGHT,
                new float[] {0f, 0.48f, 1f},
                new Color[] {new Color(0x0B1433), new Color(0x24164F), new Color(0x3A1D68)}));
        g.fillRect(0, 0, WIDTH, HEIGHT);

        glow(g, 980, 180, 430, new Color(124, 92, 255, 120));
        glow(g, 180, 80, 360, new Color(56, 189, 248, 58));
        glow(g, 620, 640, 420, new Color(192, 132, 252, 70));

        decorativeQuestion(g, 930, 250, 250, new Color(255, 255, 255, 20), -12);
        decorativeQuestion(g, 1040, 560, 170, new Color(196, 181, 253, 26), 14);
        decorativeQuestion(g, 760, 120, 120, new Color(186, 230, 253, 18), 8);

        g.setColor(new Color(255, 255, 255, 16));
        g.fill(new RoundRectangle2D.Float(760, 86, 368, 458, 42, 42));
        g.setColor(new Color(255, 255, 255, 34));
        g.setStroke(new BasicStroke(1.4f));
        g.draw(new RoundRectangle2D.Float(760, 86, 368, 458, 42, 42));

        drawLogo(g, 72, 56, 50);
        g.setFont(sansBold.deriveFont(26f));
        g.setColor(Color.WHITE);
        g.drawString("ask", 136, 90);

        drawHeadline(g, selection, 72, 214, 640, Color.WHITE);
        g.setFont(sansRegular.deriveFont(25f));
        g.setColor(new Color(0xD8D0F0));
        g.drawString(HELPER, 74, 418);

        drawAvatar(g, 844, 150, 200, avatar, displayName, new Color(0x3B2A72), Color.WHITE, new Color(255, 255, 255, 90));
        g.setFont(fit(g, sansBold, handle, 30f, 18f, 300));
        g.setColor(Color.WHITE);
        drawCentered(g, fitText(g, handle, 300), 944, 408);
        g.setFont(sansRegular.deriveFont(20f));
        g.setColor(new Color(0xCFC6EA));
        drawCentered(g, "ask.fsk.codes", 944, 444);

        g.setFont(fit(g, sansBold, address, 26f, 18f, 590));
        float addressWidth = Math.min(650, g.getFontMetrics().stringWidth(address) + 56);
        drawPill(g, 72, 500, addressWidth, 68, new Color(10, 12, 32, 120), new Color(196, 181, 253, 70));
        drawAddress(g, address, 100, 543, addressWidth - 56, Color.WHITE, 26f, true);
    }

    private void minimal(Graphics2D g, String handle, String displayName, String address, BufferedImage avatar, Selection selection) {
        g.setColor(new Color(0xF6F1E8));
        g.fillRect(0, 0, WIDTH, HEIGHT);

        g.setColor(BRAND);
        g.fillRect(0, 0, 14, HEIGHT);

        g.setColor(new Color(0xEFE6D8));
        g.fill(new RoundRectangle2D.Float(812, 0, 420, HEIGHT, 0, 0));
        g.setColor(new Color(0xE4D8C6));
        g.fillRect(812, 0, 2, HEIGHT);

        g.setFont(serifBold.deriveFont(360f));
        g.setColor(new Color(217, 79, 56, 22));
        g.drawString("?", 860, 520);

        drawLogo(g, 78, 58, 52);
        g.setFont(sansBold.deriveFont(26f));
        g.setColor(new Color(0x1E1A17));
        g.drawString("ask", 144, 94);
        g.setColor(BRAND);
        g.fill(new RoundRectangle2D.Float(78, 136, 72, 5, 5, 5));

        drawHeadline(g, selection, 76, 230, 680, new Color(0x1E1A17));
        g.setFont(sansRegular.deriveFont(25f));
        g.setColor(new Color(0x6F665E));
        g.drawString(HELPER, 78, 428);

        drawAvatar(g, 916, 168, 168, avatar, displayName, new Color(0x1E1A17), new Color(0xFFFCF8), BRAND);
        g.setFont(fit(g, sansBold, handle, 28f, 16f, 300));
        g.setColor(new Color(0x1E1A17));
        drawCentered(g, fitText(g, handle, 300), 1000, 392);
        g.setFont(sansRegular.deriveFont(20f));
        g.setColor(new Color(0x6F665E));
        drawCentered(g, "ask.fsk.codes", 1000, 428);

        g.setFont(fit(g, sansBold, address, 25f, 18f, 624));
        float addressWidth = Math.min(680, g.getFontMetrics().stringWidth(address) + 56);
        g.setColor(new Color(0x1E1A17));
        g.fill(new RoundRectangle2D.Float(76, 500, addressWidth, 66, 33, 33));
        drawAddress(g, address, 104, 542, addressWidth - 56, new Color(0xFFFCF8), 25f, true);
    }

    private void drawHeadline(Graphics2D g, Selection selection, float x, float baseline, float maxWidth, Color color) {
        float size = selection.title().size();
        Font font = serifBold.deriveFont(size);
        g.setFont(font);
        while (size > 48f && widest(g, selection.title().lines()) > maxWidth) {
            size -= 2f;
            g.setFont(serifBold.deriveFont(size));
        }
        g.setColor(color);
        float lineHeight = size * 1.08f;
        float y = baseline;
        for (String line : selection.title().lines()) {
            g.drawString(line, x, y);
            y += lineHeight;
        }
    }

    private float widest(Graphics2D g, java.util.List<String> lines) {
        FontMetrics metrics = g.getFontMetrics();
        float widest = 0;
        for (String line : lines) {
            widest = Math.max(widest, metrics.stringWidth(line));
        }
        return widest;
    }

    private void drawHandle(Graphics2D g, String handle, float x, float baseline, float maxWidth, Color color, float size) {
        g.setFont(fit(g, sansBold, handle, size, 16f, maxWidth));
        g.setColor(color);
        g.drawString(fitText(g, handle, maxWidth), x, baseline);
    }

    private void drawAddress(Graphics2D g, String address, float x, float baseline, float maxWidth, Color color, float size, boolean bold) {
        Font base = bold ? sansBold : sansRegular;
        g.setFont(fit(g, base, address, size, 16f, maxWidth));
        g.setColor(color);
        g.drawString(fitText(g, address, maxWidth), x, baseline);
    }

    private Font fit(Graphics2D g, Font base, String text, float size, float min, float maxWidth) {
        Font font = base.deriveFont(size);
        g.setFont(font);
        while (size > min && g.getFontMetrics().stringWidth(text) > maxWidth) {
            size -= 1f;
            font = base.deriveFont(size);
            g.setFont(font);
        }
        return font;
    }

    private String fitText(Graphics2D g, String text, float maxWidth) {
        FontMetrics metrics = g.getFontMetrics();
        if (metrics.stringWidth(text) <= maxWidth) {
            return text;
        }
        String value = text;
        while (value.length() > 1 && metrics.stringWidth(value + "…") > maxWidth) {
            value = value.substring(0, value.length() - 1);
        }
        return value + "…";
    }

    private void drawCentered(Graphics2D g, String text, float center, float baseline) {
        g.drawString(text, center - g.getFontMetrics().stringWidth(text) / 2f, baseline);
    }

    private void drawRight(Graphics2D g, String text, float right, float baseline) {
        g.drawString(text, right - g.getFontMetrics().stringWidth(text), baseline);
    }

    private void drawPill(Graphics2D g, float x, float y, float w, float h, Color fill, Color stroke) {
        RoundRectangle2D.Float pill = new RoundRectangle2D.Float(x, y, w, h, h, h);
        g.setColor(fill);
        g.fill(pill);
        g.setColor(stroke);
        g.setStroke(new BasicStroke(1.5f));
        g.draw(pill);
    }

    private void glow(Graphics2D g, float cx, float cy, float radius, Color color) {
        Paint previous = g.getPaint();
        g.setPaint(new RadialGradientPaint(
                new Point2D.Float(cx, cy),
                radius,
                new float[] {0f, 1f},
                new Color[] {color, new Color(color.getRed(), color.getGreen(), color.getBlue(), 0)},
                MultipleGradientPaint.CycleMethod.NO_CYCLE));
        g.fill(new Ellipse2D.Float(cx - radius, cy - radius, radius * 2, radius * 2));
        g.setPaint(previous);
    }

    private void decorativeQuestion(Graphics2D g, float x, float y, float size, Color color, double degrees) {
        AffineTransform previous = g.getTransform();
        g.rotate(Math.toRadians(degrees), x, y);
        g.setFont(serifBold.deriveFont(size));
        g.setColor(color);
        g.drawString("?", x, y);
        g.setTransform(previous);
    }

    private void drawLogo(Graphics2D g, float x, float y, float size) {
        AffineTransform previous = g.getTransform();
        g.translate(x, y);
        g.scale(size / 64f, size / 64f);
        g.setColor(BRAND);
        g.fill(new RoundRectangle2D.Float(0, 0, 64, 64, 36, 36));
        g.setColor(Color.WHITE);
        g.fill(logoMark);
        g.fill(new Ellipse2D.Float(31.2f - 3.1f, 45.4f - 3.1f, 6.2f, 6.2f));
        g.setTransform(previous);
    }

    private void drawAvatar(Graphics2D g, float x, float y, float size, BufferedImage avatar, String displayName,
                            Color fallback, Color initialsColor, Color ring) {
        Ellipse2D.Float circle = new Ellipse2D.Float(x, y, size, size);
        if (avatar != null) {
            Shape previous = g.getClip();
            g.setClip(circle);
            int side = Math.min(avatar.getWidth(), avatar.getHeight());
            int sx = (avatar.getWidth() - side) / 2;
            int sy = (avatar.getHeight() - side) / 2;
            g.drawImage(avatar, Math.round(x), Math.round(y), Math.round(x + size), Math.round(y + size),
                    sx, sy, sx + side, sy + side, null);
            g.setClip(previous);
        } else {
            g.setColor(fallback);
            g.fill(circle);
            String initials = initials(displayName);
            float fontSize = size * 0.36f;
            g.setFont(sansBold.deriveFont(fontSize));
            FontMetrics metrics = g.getFontMetrics();
            g.setColor(initialsColor);
            float textX = x + (size - metrics.stringWidth(initials)) / 2f;
            float textY = y + (size - metrics.getHeight()) / 2f + metrics.getAscent();
            g.drawString(initials, textX, textY);
        }
        g.setColor(ring);
        g.setStroke(new BasicStroke(3f));
        g.draw(circle);
    }

    static String initials(String name) {
        if (name == null) {
            return "?";
        }
        String[] parts = name.trim().split("\\s+");
        if (parts.length == 0 || parts[0].isEmpty()) {
            return "?";
        }
        String first = firstCodePoint(parts[0]);
        String second = parts.length > 1 ? firstCodePoint(parts[parts.length - 1]) : "";
        return (first + second).toUpperCase(Locale.forLanguageTag("tr-TR"));
    }

    private static String firstCodePoint(String value) {
        if (value.isEmpty()) {
            return "";
        }
        int codePoint = value.codePointAt(0);
        return new String(Character.toChars(codePoint));
    }

    private static Path2D logoMark() {
        Path2D.Float path = new Path2D.Float();
        float x = 24.5f;
        float y = 24.2f;
        path.moveTo(x, y);
        float[][] curves = {
                {0.6f, -4.8f, 4.3f, -7.7f, 8.6f, -7.7f},
                {4.8f, 0f, 8.4f, 3f, 8.4f, 7.4f},
                {0f, 3.5f, -1.9f, 5.4f, -4.6f, 7.2f},
                {-2.4f, 1.6f, -3.4f, 2.8f, -3.4f, 5.3f},
        };
        for (float[] c : curves) {
            path.curveTo(x + c[0], y + c[1], x + c[2], y + c[3], x + c[4], y + c[5]);
            x += c[4];
            y += c[5];
        }
        y += 1.1f;
        path.lineTo(x, y);
        x -= 4.6f;
        path.lineTo(x, y);
        y -= 1.6f;
        path.lineTo(x, y);
        float[][] rest = {
                {0f, -3.8f, 1.6f, -5.7f, 4.3f, -7.5f},
                {2.1f, -1.4f, 3.4f, -2.5f, 3.4f, -4.6f},
                {0f, -2f, -1.5f, -3.3f, -3.7f, -3.3f},
                {-2.2f, 0f, -3.7f, 1.3f, -4.1f, 3.9f},
        };
        for (float[] c : rest) {
            path.curveTo(x + c[0], y + c[1], x + c[2], y + c[3], x + c[4], y + c[5]);
            x += c[4];
            y += c[5];
        }
        path.closePath();
        return path;
    }

    private Font load(String path, String fallback) {
        try (InputStream input = getClass().getResourceAsStream(path)) {
            if (input != null) {
                return Font.createFont(Font.TRUETYPE_FONT, input);
            }
        } catch (Exception ignored) {
            // Bundled font yoksa mantıksal font kullanılır.
        }
        return new Font(fallback, Font.PLAIN, 12);
    }
}
