import java.awt.Color;
import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.font.FontRenderContext;
import java.awt.font.TextLayout;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import javax.imageio.ImageIO;

/**
 * Generates the launcher icons: bold white "24" on a #1976D2 blue background
 * (see promote.md, section 5.6).
 *
 * <p>Usage: {@code java tools/IconGen.java <resDir> <storeDir> [fontFile]}
 *
 * <p>Writes into resDir: the adaptive-icon foreground (108dp canvas, digits kept
 * inside the 66dp safe zone) and the legacy icons used by API 23-25 (48dp,
 * rounded square and round variants), one set per density. Writes the 512x512
 * store icon into storeDir.
 */
public class IconGen {

    static final Color BLUE = new Color(0x19, 0x76, 0xD2);
    static final String DIGITS = "24";
    static final int[] DENSITIES = {160, 240, 320, 480, 640};
    static final String[] DENSITY_NAMES = {"mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi"};

    public static void main(String[] args) throws IOException, FontFormatException {
        if (args.length < 2) {
            System.err.println("usage: java IconGen.java <resDir> <storeDir> [fontFile]");
            System.exit(2);
        }
        File resDir = new File(args[0]);
        File storeDir = new File(args[1]);
        Font font = args.length > 2
                ? Font.createFont(Font.TRUETYPE_FONT, new File(args[2]))
                : new Font(Font.SANS_SERIF, Font.BOLD, 100);

        for (int i = 0; i < DENSITIES.length; i++) {
            File dir = new File(resDir, "mipmap-" + DENSITY_NAMES[i]);
            dir.mkdirs();
            int scale = DENSITIES[i];

            int canvas = 108 * scale / 160;
            BufferedImage foreground = new BufferedImage(canvas, canvas, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = foreground.createGraphics();
            hints(g);
            drawDigits(g, font, canvas, 0.50f, Color.WHITE);
            g.dispose();
            write(foreground, new File(dir, "ic_launcher_foreground.png"));

            int legacy = 48 * scale / 160;
            write(legacyIcon(legacy, font, Shape.ROUNDED_SQUARE), new File(dir, "ic_launcher.png"));
            write(legacyIcon(legacy, font, Shape.CIRCLE), new File(dir, "ic_launcher_round.png"));
        }

        storeDir.mkdirs();
        write(legacyIcon(512, font, Shape.ROUNDED_SQUARE), new File(storeDir, "icon-512.png"));
        System.out.println("icons written to " + resDir + " and " + storeDir);
    }

    enum Shape { ROUNDED_SQUARE, CIRCLE }

    static BufferedImage legacyIcon(int size, Font font, Shape shape) {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        hints(g);
        g.setColor(BLUE);
        if (shape == Shape.CIRCLE) {
            g.fill(new Ellipse2D.Float(0, 0, size, size));
        } else {
            // Radius ~18% like the system mask for adaptive icons.
            g.fill(new RoundRectangle2D.Float(0, 0, size, size, size * 0.36f, size * 0.36f));
        }
        // Inside the 48dp legacy icon the system leaves no extra safe margin,
        // so the digits can take a slightly larger share than on the 108dp canvas.
        drawDigits(g, font, size, 0.56f, Color.WHITE);
        g.dispose();
        return img;
    }

    /** Draws DIGITS centered so that their width equals widthFraction * size. */
    static void drawDigits(Graphics2D g, Font font, int size, float widthFraction, Color color) {
        float reference = 100f;
        FontRenderContext frc = g.getFontRenderContext();
        Rectangle2D box = font.deriveFont(reference).createGlyphVector(frc, DIGITS).getVisualBounds();
        float fontSize = reference * (widthFraction * size) / (float) box.getWidth();
        // Never let the digits exceed 42% of the canvas height (keeps them inside the safe zone).
        if (box.getHeight() * fontSize / reference > 0.42f * size) {
            fontSize = reference * 0.42f * size / (float) box.getHeight();
        }
        TextLayout layout = new TextLayout(DIGITS, font.deriveFont(fontSize), frc);
        Rectangle2D bounds = layout.getBounds();
        float x = (size - (float) bounds.getWidth()) / 2f - (float) bounds.getX();
        float y = (size - (float) bounds.getHeight()) / 2f - (float) bounds.getY();
        g.setColor(color);
        layout.draw(g, x, y);
    }

    static void hints(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    }

    static void write(BufferedImage img, File file) throws IOException {
        ImageIO.write(img, "png", file);
    }
}
