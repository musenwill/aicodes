import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import javax.imageio.ImageIO;

/**
 * Generates the launcher icons: a hand-drawn-looking black ring with a red
 * ball at its centre on a white background (see promote.md, section 11).
 *
 * <p>Usage: {@code java tools/IconGen.java <resDir> <storeDir>}
 *
 * <p>Writes into resDir: the adaptive-icon foreground (108dp canvas, drawing kept
 * inside the 66dp safe zone) and the legacy icons used by API 24-25 (48dp,
 * rounded square and round variants), one set per density. Writes the 512x512
 * store icon into storeDir.
 */
public class IconGen {

    static final Color WHITE = Color.WHITE, INK = Color.BLACK, BALL = new Color(0xE5, 0x39, 0x35);
    static final Color EDGE = new Color(0xD8, 0xd8, 0xd8);   // legacy icons only: a hairline so white shows on white launchers
    static final int[] DENSITIES = {160, 240, 320, 480, 640};
    static final String[] DENSITY_NAMES = {"mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi"};

    public static void main(String[] args) throws IOException {
        if (args.length < 2) {
            System.err.println("usage: java IconGen.java <resDir> <storeDir>");
            System.exit(2);
        }
        File resDir = new File(args[0]);
        File storeDir = new File(args[1]);

        for (int i = 0; i < DENSITIES.length; i++) {
            File dir = new File(resDir, "mipmap-" + DENSITY_NAMES[i]);
            dir.mkdirs();
            double scale = DENSITIES[i] / 160.0;

            int canvas = (int) Math.round(108 * scale);
            BufferedImage foreground = new BufferedImage(canvas, canvas, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = foreground.createGraphics();
            hints(g);
            // Everything in dp: the ring spans 46dp, the ball is 15dp.
            drawEmblem(g, canvas / 2.0, canvas / 2.0, 23 * scale, 4.5 * scale, 7.5 * scale);
            g.dispose();
            write(foreground, new File(dir, "ic_launcher_foreground.png"));

            int legacy = (int) Math.round(48 * scale);
            write(legacyIcon(legacy, scale, Shape.ROUNDED_SQUARE), new File(dir, "ic_launcher.png"));
            write(legacyIcon(legacy, scale, Shape.CIRCLE), new File(dir, "ic_launcher_round.png"));
        }

        storeDir.mkdirs();
        write(legacyIcon(512, 512 / 48.0, Shape.ROUNDED_SQUARE), new File(storeDir, "icon-512.png"));
        System.out.println("icons written to " + resDir + " and " + storeDir);
    }

    enum Shape { ROUNDED_SQUARE, CIRCLE }

    /** Legacy icon: white tile with a hairline edge, then the emblem. Size is in px, scale is px per dp. */
    static BufferedImage legacyIcon(int size, double scale, Shape shape) {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        hints(g);
        double inset = 0.5 * scale + 0.5;
        if (shape == Shape.CIRCLE) {
            g.setColor(WHITE);
            g.fill(new Ellipse2D.Double(inset, inset, size - 2 * inset, size - 2 * inset));
            g.setColor(EDGE);
            g.setStroke(new BasicStroke((float) Math.max(1.0, scale)));
            g.draw(new Ellipse2D.Double(inset, inset, size - 2 * inset, size - 2 * inset));
        } else {
            double r = size * 0.18;
            g.setColor(WHITE);
            g.fill(new RoundRectangle2D.Double(inset, inset, size - 2 * inset, size - 2 * inset, r, r));
            g.setColor(EDGE);
            g.setStroke(new BasicStroke((float) Math.max(1.0, scale)));
            g.draw(new RoundRectangle2D.Double(inset, inset, size - 2 * inset, size - 2 * inset, r, r));
        }
        // The emblem takes 70% of the tile: ring outer radius 17dp, stroke 3.2dp, ball radius 5.5dp.
        drawEmblem(g, size / 2.0, size / 2.0, 17 * scale, 3.2 * scale, 5.5 * scale);
        g.dispose();
        return img;
    }

    /** Ring of the given outer radius and stroke width, ball of the given radius, both centred on (cx, cy). */
    static void drawEmblem(Graphics2D g, double cx, double cy, double outer, double stroke, double ball) {
        double r = outer - stroke / 2;
        g.setColor(INK);
        g.setStroke(new BasicStroke((float) stroke, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Ellipse2D.Double(cx - r, cy - r, 2 * r, 2 * r));
        g.setColor(BALL);
        g.fill(new Ellipse2D.Double(cx - ball, cy - ball, 2 * ball, 2 * ball));
    }

    static void hints(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
    }

    static void write(BufferedImage img, File file) throws IOException {
        ImageIO.write(img, "png", file);
    }
}
