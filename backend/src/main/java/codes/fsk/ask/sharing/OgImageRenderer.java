package codes.fsk.ask.sharing;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Shape;
import java.awt.geom.Ellipse2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import javax.imageio.ImageIO;
import org.springframework.stereotype.Component;

@Component
public class OgImageRenderer {

    public record Line(String author, String text) {}

    private final Font sansRegular;
    private final Font sansBold;
    private final Font serifBold;

    public OgImageRenderer() {
        sansRegular = load("/fonts/NotoSans-R.ttf", Font.SANS_SERIF);
        sansBold = load("/fonts/NotoSans-B.ttf", Font.SANS_SERIF);
        serifBold = load("/fonts/NotoSerif-B.ttf", Font.SERIF);
    }

    public byte[] render(String eyebrow, String title, String handle, String url, List<Line> lines) {
        return render(eyebrow, title, handle, url, lines, null);
    }

    public byte[] render(String eyebrow, String title, String handle, String url, List<Line> lines,
                         BufferedImage avatar) {
        int width = 1200;
        int height = 630;
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);

        Color background = new Color(0xF4, 0xEF, 0xE7);
        Color ink = new Color(0x1E, 0x1A, 0x17);
        Color muted = new Color(0x6F, 0x66, 0x5E);
        Color accent = new Color(0xD9, 0x4F, 0x38);
        Color card = new Color(0xFF, 0xFC, 0xF8);

        g.setColor(background);
        g.fillRect(0, 0, width, height);

        g.setColor(accent);
        g.fill(new RoundRectangle2D.Float(64, 58, 54, 54, 18, 18));
        g.setColor(Color.WHITE);
        g.setFont(serifBold.deriveFont(Font.BOLD, 34f));
        g.drawString("?", 82, 98);

        g.setColor(ink);
        g.setFont(sansBold.deriveFont(30f));
        g.drawString("Ask", 134, 96);
        g.setColor(muted);
        g.setFont(sansRegular.deriveFont(22f));
        g.drawString(eyebrow, 210, 95);

        int y = 160;
        boolean noLines = lines == null || lines.isEmpty();
        if (noLines) {
            g.setColor(ink);
            Font titleFont = serifBold.deriveFont(58f);
            g.setFont(titleFont);
            for (String line : wrap(g, title, width - 160, 3)) {
                g.drawString(line, 72, y + 50);
                y += 72;
            }
            y += 20;
            g.setColor(muted);
            g.setFont(sansRegular.deriveFont(30f));
            g.drawString(handle, 72, y + 40);
        } else {
            int shown = 0;
            for (Line line : lines) {
                boolean imageFull = shown >= 3 || y > 470;
                if (imageFull) {
                    break;
                }
                boolean owner = !"Anonim".equals(line.author());
                g.setFont(sansRegular.deriveFont(27f));
                List<String> wrapped = wrap(g, line.text(), 900, 2);
                int boxHeight = 54 + wrapped.size() * 38;
                int x = owner ? 190 : 72;
                int trailingSpace = owner ? 0 : 118;
                int boxWidth = width - 72 - x - trailingSpace;
                Color bubbleColor = owner ? new Color(0x1E, 0x1A, 0x17) : card;
                g.setColor(bubbleColor);
                g.fill(new RoundRectangle2D.Float(x, y, boxWidth, boxHeight, 28, 28));
                g.setFont(sansBold.deriveFont(19f));
                Color authorColor = owner ? new Color(0xF0, 0xB4, 0xA6) : accent;
                g.setColor(authorColor);
                g.drawString(line.author(), x + 28, y + 34);
                g.setFont(sansRegular.deriveFont(27f));
                Color textColor = owner ? Color.WHITE : ink;
                g.setColor(textColor);
                int ty = y + 72;
                for (String text : wrapped) {
                    g.drawString(text, x + 28, ty);
                    ty += 38;
                }
                y += boxHeight + 16;
                shown++;
            }
        }

        if (avatar != null) {
            int size = 180;
            int x = width - 72 - size;
            int avatarY = 150;
            Shape previousClip = g.getClip();
            g.setClip(new Ellipse2D.Float(x, avatarY, size, size));
            int side = Math.min(avatar.getWidth(), avatar.getHeight());
            int sx = (avatar.getWidth() - side) / 2;
            int sy = (avatar.getHeight() - side) / 2;
            g.drawImage(avatar, x, avatarY, x + size, avatarY + size, sx, sy, sx + side, sy + side, null);
            g.setClip(previousClip);
            g.setColor(card);
            g.setStroke(new BasicStroke(6f));
            g.drawOval(x, avatarY, size, size);
        }

        g.setColor(ink);
        g.setFont(sansBold.deriveFont(24f));
        g.drawString(url, 72, height - 48);
        g.setColor(muted);
        g.setFont(sansRegular.deriveFont(20f));
        String brand = "An experiment by FSK Lab";
        FontMetrics metrics = g.getFontMetrics();
        g.drawString(brand, width - 72 - metrics.stringWidth(brand), height - 48);
        g.dispose();

        try {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            ImageIO.write(image, "png", output);
            return output.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Önizleme görseli oluşturulamadı", e);
        }
    }

    private List<String> wrap(Graphics2D g, String text, int maxWidth, int maxLines) {
        List<String> result = new ArrayList<>();
        if (text == null) {
            return result;
        }
        String normalized = text.replace('\n', ' ').replaceAll("\\s+", " ").trim();
        FontMetrics metrics = g.getFontMetrics();
        StringBuilder current = new StringBuilder();
        for (String word : normalized.split(" ")) {
            boolean firstWord = current.isEmpty();
            String candidate = firstWord ? word : current + " " + word;
            if (metrics.stringWidth(candidate) <= maxWidth) {
                current.setLength(0);
                current.append(candidate);
                continue;
            }
            if (!current.isEmpty()) {
                result.add(current.toString());
                current.setLength(0);
            }
            while (metrics.stringWidth(word) > maxWidth && word.length() > 1) {
                int cut = word.length();
                while (cut > 1 && metrics.stringWidth(word.substring(0, cut)) > maxWidth) {
                    cut--;
                }
                result.add(word.substring(0, cut));
                word = word.substring(cut);
            }
            current.append(word);
            if (result.size() >= maxLines) {
                break;
            }
        }
        boolean appendRemaining = !current.isEmpty() && result.size() < maxLines;
        if (appendRemaining) {
            result.add(current.toString());
        }
        if (result.size() > maxLines) {
            result = new ArrayList<>(result.subList(0, maxLines));
        }
        boolean truncated = metrics.stringWidth(normalized) > maxWidth * maxLines;
        boolean markTruncation = truncated && !result.isEmpty();
        if (markTruncation) {
            int last = result.size() - 1;
            String line = result.get(last);
            while (!line.isEmpty() && metrics.stringWidth(line + "…") > maxWidth) {
                line = line.substring(0, line.length() - 1);
            }
            result.set(last, line + "…");
        }
        return result;
    }

    private Font load(String path, String fallback) {
        try (InputStream input = getClass().getResourceAsStream(path)) {
            if (input != null) {
                return Font.createFont(Font.TRUETYPE_FONT, input);
            }
        } catch (Exception ignored) {
            // Fall back to a logical font if the bundled font cannot be read.
        }
        return new Font(fallback, Font.PLAIN, 12);
    }
}
