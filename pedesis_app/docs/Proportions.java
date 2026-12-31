import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/**
 * pedesis 界面对象比例图。参数与 promote.md 第 3 节一致；
 * 参考屏 393 × 873 dp（6.7 英寸 20:9，1080 × 2400 像素，440 dpi）。
 *
 * 用法：java Proportions.java <输出.png>
 */
public class Proportions {
    static final double SW = 393, SH = 873;                                 // 参考屏，dp
    static final double LINE = 8, BALL_D = 28, BTN_D = 48, BTN_IN = 32;     // 线宽、球径、圆钮直径、圆钮离边，dp
    static final double K_IN = 1;                                            // 合格条件：最大内切圆半径 ≥ K_IN 倍球径（2026-12-31 由 3 改为 1）
    static final double R_IN = K_IN * BALL_D, R_OUT = R_IN + LINE;           // 最小合格区域：内径半径、外径半径
    static final double MM_PER_DP = 69.85 / SW;                              // 6.7 英寸 20:9 屏宽 69.85mm

    static final Color BALL = new Color(0xE5, 0x39, 0x35);
    static final Color BTN = new Color(0xED, 0xED, 0xED), BTN_GLYPH = new Color(0x9E, 0x9E, 0x9E);
    static final Color GUIDE = new Color(0x1E, 0x88, 0xE5), ANNO = new Color(0x9E, 0x9E, 0x9E);
    static final Color TEXT = new Color(0x37, 0x47, 0x4F), DARK = new Color(0x26, 0x32, 0x38);

    static final double K = 0.9;                          // 主图比例：1dp = 0.9px
    static final double X0 = 40, Y0 = 50;                 // 手机画布左上角在图中的位置
    static final int LEFT = 0, CENTER = 1, RIGHT = 2;     // 文字对齐

    public static void main(String[] args) throws Exception {
        int w = 1320, h = 900;
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, w, h);

        Font base = cjkFont();
        Font t22 = base.deriveFont(Font.BOLD, 22f), t18 = base.deriveFont(Font.BOLD, 18f),
             t16 = base.deriveFont(Font.BOLD, 16f), t16n = base.deriveFont(Font.PLAIN, 16f),
             t15 = base.deriveFont(Font.PLAIN, 15f), t14 = base.deriveFont(Font.PLAIN, 14f),
             t13 = base.deriveFont(Font.PLAIN, 13f);

        drawPhone(g, t18, t16, t14, t13);
        drawTitle(g, t22, t14);
        drawZoom(g, t16n, t13, t14);
        drawLegend(g, t15, t13);
        g.dispose();

        File out = new File(args[0]);
        ImageIO.write(img, "png", out);
        System.out.println("wrote " + out.getAbsolutePath());
    }

    static String dp(double v) { return v == Math.rint(v) ? String.valueOf((long) v) : String.format("%.1f", v); }
    static String mm(double v) { return String.format("%.1f", v * MM_PER_DP); }
    static String pct(double v) { return Math.round(v * 100) + "%"; }

    // ---------- 主图：整块屏幕 ----------

    static double px(double dx) { return X0 + dx * K; }
    static double py(double dy) { return Y0 + dy * K; }

    static void drawPhone(Graphics2D g, Font t18, Font t16, Font t14, Font t13) {
        double w = SW * K, h = SH * K;
        g.setColor(new Color(0xCF, 0xD8, 0xDC));
        g.fill(new RoundRectangle2D.Double(X0 - 10, Y0 - 10, w + 20, h + 20, 36, 36));   // 机身
        g.setColor(Color.WHITE);
        g.fill(new Rectangle2D.Double(X0, Y0, w, h));                                   // 画布

        // 打孔区：画布覆盖到这里
        double cx = px(SW / 2);
        disc(g, cx, py(18), 11 * K, DARK);
        text(g, "打孔区（也在画布内）", cx + 18 * K, py(23), t13, ANNO, LEFT);

        // 最小合格区域：黑色环 = 线条；蓝色虚线 = 内径
        double cy = py(SH * 0.40);
        disc(g, cx, cy, R_OUT * K, Color.BLACK);
        disc(g, cx, cy, R_IN * K, Color.WHITE);
        dashedCircle(g, cx, cy, R_IN * K, GUIDE);
        dimH(g, px(SW / 2 - R_IN), px(SW / 2 + R_IN), cy, GUIDE);                         // 内径标注，压在球下面
        disc(g, cx, cy, BALL_D / 2 * K, BALL);                                            // 小球在出生点

        // 标题块
        text(g, "最小合格区域", cx, py(118), t18, TEXT, CENTER);
        text(g, "内径 " + dp(R_IN * 2) + "dp（半径 " + dp(K_IN) + "d）· 外径 " + dp(R_OUT * 2) + "dp", cx, py(144), t16, TEXT, CENTER);
        text(g, "圈最窄处也要有这么宽，否则抬笔后消失", cx, py(168), t14, ANNO, CENTER);
        text(g, "中央红点是小球 Ø" + dp(BALL_D) + "dp，也是它的出生点", cx, py(192), t14, ANNO, CENTER);

        // 外径标注
        double dy = py(SH * 0.40 + R_OUT + 16);
        g.setColor(ANNO);
        g.setStroke(new BasicStroke(1f));
        g.draw(new Line2D.Double(cx - R_OUT * K, cy, cx - R_OUT * K, dy + 4));
        g.draw(new Line2D.Double(cx + R_OUT * K, cy, cx + R_OUT * K, dy + 4));
        dimH(g, cx - R_OUT * K, cx + R_OUT * K, dy, ANNO);
        text(g, "外径 " + dp(R_OUT * 2) + "dp，约为屏宽的 " + pct(R_OUT * 2 / SW), cx, dy + 22, t14, ANNO, CENTER);

        // 线宽引线
        leader(g, cx + 38 * K, cy + 36 * K, cx + R_IN * K * 0.766, cy + R_IN * K * 0.643, ANNO);
        text(g, "线宽 " + dp(LINE) + "dp", cx + 36 * K, cy + 40 * K, t14, TEXT, RIGHT);

        // 清屏圆钮
        double bx = px(BTN_IN + BTN_D / 2), by = py(SH - BTN_IN - BTN_D / 2);
        disc(g, bx, by, BTN_D / 2 * K, BTN);
        g.setColor(BTN_GLYPH);
        g.fill(new RoundRectangle2D.Double(bx - 10 * K, by - 9 * K, 20 * K, 3 * K, 1.5 * K, 1.5 * K));    // 盖
        g.fill(new RoundRectangle2D.Double(bx - 3 * K, by - 12.5 * K, 6 * K, 3 * K, 1.5 * K, 1.5 * K));  // 提手
        g.fill(new RoundRectangle2D.Double(bx - 8 * K, by - 4.5 * K, 16 * K, 16 * K, 2.5 * K, 2.5 * K)); // 桶身
        dimH(g, px(0), bx - BTN_D / 2 * K, by, ANNO);
        dimV(g, py(SH), by + BTN_D / 2 * K, bx, ANNO);
        text(g, "清屏圆钮", px(10), py(748), t16, TEXT, LEFT);
        text(g, "Ø" + dp(BTN_D) + "dp，离左边和下边各 " + dp(BTN_IN) + "dp", px(10), py(770), t14, ANNO, LEFT);
        leader(g, px(96), py(778), bx, by - BTN_D / 2 * K - 3, ANNO);

        // 图注
        text(g, "参考屏 " + dp(SW) + " × " + dp(SH) + " dp = 6.7 英寸 20:9（1080 × 2400 像素，440 dpi）",
             X0 + w / 2, Y0 + h + 36, t13, ANNO, CENTER);
    }

    // ---------- 右侧：标题、局部放大、图例 ----------

    static void drawTitle(Graphics2D g, Font t22, Font t14) {
        text(g, "pedesis 界面对象比例图", 560, 62, t22, DARK, LEFT);
        text(g, "按参考屏等比绘制。小球画在最小合格区域的中心，也就是它的出生点。",
             560, 90, t14, ANNO, LEFT);
    }

    static void drawZoom(Graphics2D g, Font t16, Font t13, Font t14) {
        double z = 10;                                             // 放大比例：1dp = 10px
        double left = 560, right = 1000, top = 115, bottom = 590;
        g.setColor(Color.WHITE);
        g.fill(new Rectangle2D.Double(left, top, right - left, bottom - top));
        double wallTop = bottom - LINE * z;
        g.setColor(Color.BLACK);
        g.fill(new Rectangle2D.Double(left, wallTop, right - left, bottom - wallTop));   // 一段墙

        double r = BALL_D / 2 * z, bxc = 710, byc = wallTop - r;         // 小球贴着墙
        disc(g, bxc, byc, r, BALL);
        g.setColor(Color.WHITE);
        g.setStroke(new BasicStroke(2f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[]{10f, 8f}, 0f));
        g.draw(new Line2D.Double(bxc, byc, bxc, wallTop));               // 球心到墙边 = r
        g.setStroke(new BasicStroke(1f));
        disc(g, bxc, byc, 4, Color.WHITE);

        dimV(g, byc - r, wallTop, 880, ANNO);                            // 球径
        text(g, "Ø" + dp(BALL_D) + "dp", 894, byc - 2, t16, TEXT, LEFT);
        text(g, "半径 " + dp(BALL_D / 2) + "dp", 894, byc + 20, t13, ANNO, LEFT);
        dimV(g, wallTop, bottom, 610, Color.WHITE);                      // 线宽
        text(g, "线宽 " + dp(LINE) + "dp", 626, (wallTop + bottom) / 2 + 6, t16, Color.WHITE, LEFT);

        g.setColor(new Color(0xCF, 0xD8, 0xDC));
        g.setStroke(new BasicStroke(1f));
        g.draw(new Rectangle2D.Double(left, top, right - left, bottom - top));

        text(g, "局部放大（1dp = 10px）：小球贴到线边缘的一瞬。球边缘贴线，此时球心离线边缘正好 " + dp(BALL_D / 2) + "dp。",
             560, 618, t14, ANNO, LEFT);
    }

    static void drawLegend(Graphics2D g, Font t15, Font t13) {
        double x1 = 560, x2 = 760, x3 = 1000, x4 = 1225, y = 668, step = 27;
        Font head = t15.deriveFont(Font.BOLD, 15f);
        text(g, "对象", x1, y, head, DARK, LEFT);
        text(g, "大小", x2, y, head, DARK, LEFT);
        text(g, "参考屏上实际", x3, y, head, DARK, LEFT);
        text(g, "占屏宽", x4, y, head, DARK, LEFT);
        g.setColor(new Color(0xCF, 0xD8, 0xDC));
        g.setStroke(new BasicStroke(1f));
        g.draw(new Line2D.Double(x1, y + 8, 1290, y + 8));
        String[][] rows = {
            {"画布", dp(SW) + " × " + dp(SH) + " dp", mm(SW) + " × " + mm(SH) + " mm", "100%"},
            {"最小合格区域", "内径 " + dp(R_IN * 2) + "dp / 外径 " + dp(R_OUT * 2) + "dp",
                 mm(R_IN * 2) + " / " + mm(R_OUT * 2) + " mm", pct(R_IN * 2 / SW) + " / " + pct(R_OUT * 2 / SW)},
            {"清屏圆钮", "Ø" + dp(BTN_D) + "dp，离边 " + dp(BTN_IN) + "dp",
                 "Ø" + mm(BTN_D) + " mm，离边 " + mm(BTN_IN) + " mm", pct(BTN_D / SW)},
            {"小球", "Ø" + dp(BALL_D) + "dp", "Ø" + mm(BALL_D) + " mm", pct(BALL_D / SW)},
            {"线条", "宽 " + dp(LINE) + "dp", "宽 " + mm(LINE) + " mm", pct(LINE / SW)},
        };
        int i = 1;
        for (String[] row : rows) {
            text(g, row[0], x1, y + step * i, t15, TEXT, LEFT);
            text(g, row[1], x2, y + step * i, t15, TEXT, LEFT);
            text(g, row[2], x3, y + step * i, t15, TEXT, LEFT);
            text(g, row[3], x4, y + step * i, t15, TEXT, LEFT);
            i++;
        }
        text(g, "mm 按 6.7 英寸屏的屏宽 69.9mm 折算（1dp ≈ 0.178mm）。密度设为 480dpi、逻辑宽 360dp 的手机上，",
             560, 842, t13, ANNO, LEFT);
        text(g, "各对象占屏的比例再大约 9%。比例以 dp 为准，mm 只是直观参考。",
             560, 864, t13, ANNO, LEFT);
    }

    // ---------- 工具 ----------

    static Font cjkFont() {
        Font fallback = null;
        for (String n : GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()) {
            Font f = new Font(n, Font.PLAIN, 12);
            if (!f.canDisplay('中')) continue;
            if (n.contains("CJK SC") || n.contains("CJK Mono SC")) return f;
            if (fallback == null) fallback = f;
        }
        return fallback != null ? fallback : new Font(Font.SANS_SERIF, Font.PLAIN, 12);
    }

    static void disc(Graphics2D g, double cx, double cy, double r, Color c) {
        g.setColor(c);
        g.fill(new Ellipse2D.Double(cx - r, cy - r, 2 * r, 2 * r));
    }

    static void dashedCircle(Graphics2D g, double cx, double cy, double r, Color c) {
        g.setColor(c);
        g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10f, new float[]{10f, 8f}, 0f));
        g.draw(new Ellipse2D.Double(cx - r, cy - r, 2 * r, 2 * r));
        g.setStroke(new BasicStroke(1f));
    }

    static void leader(Graphics2D g, double x1, double y1, double x2, double y2, Color c) {
        g.setColor(c);
        g.setStroke(new BasicStroke(1.2f));
        g.draw(new Line2D.Double(x1, y1, x2, y2));
        disc(g, x2, y2, 2.5, c);
        g.setStroke(new BasicStroke(1f));
    }

    static void arrow(Graphics2D g, double tipX, double tipY, double dx, double dy, Color c) {
        double s = 9;
        double bx = tipX - dx * s, by = tipY - dy * s;
        Path2D p = new Path2D.Double();
        p.moveTo(tipX, tipY);
        p.lineTo(bx - dy * s * 0.42, by + dx * s * 0.42);
        p.lineTo(bx + dy * s * 0.42, by - dx * s * 0.42);
        p.closePath();
        g.setColor(c);
        g.fill(p);
    }

    static void dimH(Graphics2D g, double x1, double x2, double y, Color c) {
        g.setColor(c);
        g.setStroke(new BasicStroke(1.2f));
        g.draw(new Line2D.Double(x1, y, x2, y));
        g.setStroke(new BasicStroke(1f));
        arrow(g, x1, y, -1, 0, c);
        arrow(g, x2, y, 1, 0, c);
    }

    static void dimV(Graphics2D g, double y1, double y2, double x, Color c) {
        g.setColor(c);
        g.setStroke(new BasicStroke(1.2f));
        g.draw(new Line2D.Double(x, y1, x, y2));
        g.setStroke(new BasicStroke(1f));
        arrow(g, x, y1, 0, -1, c);
        arrow(g, x, y2, 0, 1, c);
    }

    static void text(Graphics2D g, String s, double x, double y, Font f, Color c, int align) {
        g.setFont(f);
        g.setColor(c);
        FontMetrics fm = g.getFontMetrics(f);
        double dx = align == CENTER ? -fm.stringWidth(s) / 2.0 : align == RIGHT ? -fm.stringWidth(s) : 0;
        g.drawString(s, (float) (x + dx), (float) y);
    }
}
