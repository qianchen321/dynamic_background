package dev.dynamicbackground;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.io.File;
import java.util.Arrays;
import java.util.Locale;

public final class SeqBench {

    public static void main(String[] args) throws Exception {
        File dir = new File(args[0]);
        int limit = args.length > 1 ? Integer.parseInt(args[1]) : 0;
        File dump = args.length > 2 ? new File(args[2]) : null;
        if (dump != null) {
            dump.mkdirs();
        }

        long t0 = System.nanoTime();
        SeqReader reader = new SeqReader(dir);
        long open = System.nanoTime() - t0;
        System.out.println("frames=" + reader.count() + " size=" + reader.width() + "x" + reader.height()
                + " open=" + fmt(open / 1e6) + "ms");

        int n = limit > 0 ? limit : reader.count();

        long decodeTotal = 0;
        for (int i = 0; i < n; i++) {
            long a = System.nanoTime();
            reader.read(i);
            decodeTotal += System.nanoTime() - a;
        }
        System.out.println("decode only: avg=" + fmt(decodeTotal / 1e6 / n) + "ms");

        Pipeline pipe = new Pipeline(reader, Color.BLACK, 0.32f, 2560);
        long[] us = new long[n];
        long total = 0;
        for (int i = 0; i < n; i++) {
            long a = System.nanoTime();
            Frame f = pipe.next();
            long d = System.nanoTime() - a;
            us[i] = d / 1000;
            total += d;
            if (dump != null && i < 6) {
                ImageIO.write(f.img, "png", new File(dump, "out" + i + ".png"));
            }
            if (i == 0) {
                System.out.println("canvas=" + f.img.getWidth() + "x" + f.img.getHeight()
                        + " dirty=" + f.dx + "," + f.dy + "," + f.dw + "," + f.dh);
            }
        }
        long[] sorted = us.clone();
        Arrays.sort(sorted);
        System.out.printf(Locale.ROOT, "pipeline: avg=%.1fms median=%.1fms p95=%.1fms max=%.1fms -> %.1f fps%n",
                total / 1e6 / n, sorted[n / 2] / 1000.0, sorted[(int) (n * 0.95)] / 1000.0,
                sorted[n - 1] / 1000.0, 1e9 * n / (double) total);

        Runtime rt = Runtime.getRuntime();
        System.out.println("heap=" + (rt.totalMemory() - rt.freeMemory()) / 1048576 + "MB / max "
                + rt.maxMemory() / 1048576 + "MB, cpus=" + rt.availableProcessors());

        pipe.close();
        reader.close();
    }

    private static String fmt(double v) {
        return String.format(Locale.ROOT, "%.1f", v);
    }
}
