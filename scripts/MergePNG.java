import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;

/** 把几张同尺寸 PNG 叠加（alpha 取最大），用法: java MergePNG out.png in1.png in2.png ... */
public class MergePNG {
    public static void main(String[] args) throws Exception {
        BufferedImage out = null;
        for (int i = 1; i < args.length; i++) {
            BufferedImage img = ImageIO.read(new File(args[i]));
            if (out == null) {
                out = new BufferedImage(img.getWidth(), img.getHeight(), BufferedImage.TYPE_INT_ARGB);
            }
            for (int y = 0; y < img.getHeight(); y++) {
                for (int x = 0; x < img.getWidth(); x++) {
                    int a = (img.getRGB(x, y) >>> 24) & 0xff;
                    if (a == 0) continue;
                    int prev = (out.getRGB(x, y) >>> 24) & 0xff;
                    int use = Math.max(a, prev);
                    out.setRGB(x, y, (use << 24) | 0xFFFFFF);
                }
            }
        }
        ImageIO.write(out, "png", new File(args[0]));
        System.out.println("wrote " + args[0]);
    }
}
