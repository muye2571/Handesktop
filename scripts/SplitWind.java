import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 把 ic_wind_person.png 按连通区域拆成多张同尺寸 PNG（只保留一块），
 * 方便在 Compose 里给三根风线分别上色。
 *
 * 用法: java SplitWind <源png> <输出前缀>
 */
public class SplitWind {

    static class Comp {
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, maxX = -1, maxY = -1;
        List<Integer> pixels = new ArrayList<>();
    }

    public static void main(String[] args) throws Exception {
        File src = new File(args[0]);
        String prefix = args[1];
        BufferedImage img = ImageIO.read(src);
        int w = img.getWidth(), h = img.getHeight();

        boolean[] mask = new boolean[w * h];
        int[] alpha = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int argb = img.getRGB(x, y);
                alpha[y * w + x] = (argb >>> 24) & 0xff;
                mask[y * w + x] = alpha[y * w + x] > 128;
            }
        }

        boolean[] seen = new boolean[w * h];
        List<Comp> comps = new ArrayList<>();
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        for (int i = 0; i < mask.length; i++) {
            if (!mask[i] || seen[i]) continue;
            Comp c = new Comp();
            queue.clear();
            queue.add(i);
            seen[i] = true;
            while (!queue.isEmpty()) {
                int p = queue.poll();
                int px = p % w, py = p / w;
                c.pixels.add(p);
                c.minX = Math.min(c.minX, px);
                c.minY = Math.min(c.minY, py);
                c.maxX = Math.max(c.maxX, px);
                c.maxY = Math.max(c.maxY, py);
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        if (dx == 0 && dy == 0) continue;
                        int nx = px + dx, ny = py + dy;
                        if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                        int np = ny * w + nx;
                        if (mask[np] && !seen[np]) {
                            seen[np] = true;
                            queue.add(np);
                        }
                    }
                }
            }
            comps.add(c);
        }

        comps.sort(Comparator.comparingInt((Comp c) -> c.minY).thenComparingInt(c -> c.minX));

        int idx = 0;
        for (Comp c : comps) {
            BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            for (int p : c.pixels) {
                int a = alpha[p];
                out.setRGB(p % w, p / w, (a << 24) | 0xFFFFFF);
            }
            File f = new File(prefix + idx + ".png");
            ImageIO.write(out, "png", f);
            System.out.printf("%s area=%d bbox=(%d,%d)-(%d,%d)%n",
                    f.getName(), c.pixels.size(), c.minX, c.minY, c.maxX, c.maxY);
            idx++;
        }
        System.out.println("components=" + comps.size());
    }
}
