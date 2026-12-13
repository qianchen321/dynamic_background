package dev.dynamicbackground;

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;

final class Pipeline implements AutoCloseable {

    private final FrameSource source;
    private final Color bg;
    private final float opacity;
    private final int canvasW;
    private final int canvasH;

    private final ArrayBlockingQueue<BufferedImage> ahead = new ArrayBlockingQueue<>(2);
    private final Thread worker;

    private volatile boolean running = true;
    private volatile IOException failure;
    private BufferedImage prev;

    Pipeline(FrameSource source, Color bg, float opacity, int maxWidth) {
        this.source = source;
        this.bg = bg;
        this.opacity = opacity;
        int w = source.width();
        int h = source.height();
        if (w > maxWidth) {
            h = Math.max(1, Math.round((float) h * maxWidth / w));
            w = maxWidth;
        }
        this.canvasW = w;
        this.canvasH = h;
        this.worker = new Thread(this::decodeLoop, "AniBG-frames");
        this.worker.setDaemon(true);
        this.worker.setPriority(Thread.MIN_PRIORITY + 2);
        this.worker.start();
    }

    int count() {
        return source.count();
    }

    int width() {
        return canvasW;
    }

    int height() {
        return canvasH;
    }

    Frame next() throws IOException {
        BufferedImage src = await();
        BufferedImage out = compose(src);
        float[] rect = diff(prev, out);
        prev = out;
        return new Frame(out, rect);
    }

    private void decodeLoop() {
        int n = Math.max(1, source.count());
        int i = 0;
        try {
            while (running) {
                BufferedImage img = source.read(i % n);
                i = (i + 1) % n;
                while (running && !ahead.offer(img, 100, TimeUnit.MILLISECONDS)) {
                }
            }
        } catch (InterruptedException ignored) {
        } catch (IOException e) {
            failure = e;
        } catch (Throwable t) {
            failure = new IOException(t);
        }
    }

    private BufferedImage await() throws IOException {
        while (true) {
            IOException f = failure;
            if (f != null) {
                throw f;
            }
            if (!running) {
                throw new InterruptedIOException("pipeline closed");
            }
            try {
                BufferedImage img = ahead.poll(100, TimeUnit.MILLISECONDS);
                if (img != null) {
                    return img;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new InterruptedIOException("pipeline interrupted");
            }
        }
    }

    private BufferedImage compose(BufferedImage src) {
        BufferedImage out = new BufferedImage(canvasW, canvasH, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setColor(bg);
            g.fillRect(0, 0, canvasW, canvasH);
            g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, opacity));
            if (canvasW != src.getWidth() || canvasH != src.getHeight()) {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(src, 0, 0, canvasW, canvasH, null);
            } else {
                g.drawImage(src, 0, 0, null);
            }
        } finally {
            g.dispose();
        }
        return out;
    }

    private static float[] diff(BufferedImage a, BufferedImage b) {
        if (a == null || a.getWidth() != b.getWidth() || a.getHeight() != b.getHeight()) {
            return Frame.FULL;
        }
        int w = b.getWidth();
        int h = b.getHeight();
        int[] pa = ((DataBufferInt) a.getRaster().getDataBuffer()).getData();
        int[] pb = ((DataBufferInt) b.getRaster().getDataBuffer()).getData();
        int minX = w;
        int minY = h;
        int maxX = -1;
        int maxY = -1;
        for (int y = 0; y < h; y++) {
            int row = y * w;
            for (int x = 0; x < w; x++) {
                if (pa[row + x] == pb[row + x]) {
                    continue;
                }
                if (x < minX) minX = x;
                if (x > maxX) maxX = x;
                if (y < minY) minY = y;
                if (y > maxY) maxY = y;
            }
        }
        if (maxX < 0) {
            return Frame.NONE;
        }
        float fx = (float) minX / w;
        float fy = (float) minY / h;
        float fw = (float) (maxX - minX + 1) / w;
        float fh = (float) (maxY - minY + 1) / h;
        return new float[]{
                Math.max(0f, fx - 0.004f),
                Math.max(0f, fy - 0.004f),
                Math.min(1f, fw + 0.008f),
                Math.min(1f, fh + 0.008f)
        };
    }

    @Override
    public void close() {
        running = false;
        worker.interrupt();
        ahead.clear();
        try {
            worker.join(500);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
