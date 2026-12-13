package dev.dynamicbackground;

import com.intellij.openapi.diagnostic.Logger;

import java.awt.Color;
import java.io.File;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;

final class FrameEngine {

    private static final Logger LOG = Logger.getInstance(FrameEngine.class);
    private static final int MAX_CANVAS_W = 2560;

    private final File file;
    private final float opacity;
    private final Color bg;

    private final ArrayBlockingQueue<Frame> queue = new ArrayBlockingQueue<>(2);
    private volatile boolean running;
    private Thread thread;
    private FrameSource source;

    FrameEngine(File file, float opacity, Color bg) {
        this.file = file;
        this.opacity = opacity;
        this.bg = bg;
    }

    void start() {
        running = true;
        thread = new Thread(this::loop, "AniBG-decoder");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY + 2);
        thread.start();
    }

    Frame poll() {
        return queue.poll();
    }

    void stop() {
        running = false;
        Thread t = thread;
        if (t != null) {
            t.interrupt();
        }
        queue.clear();
    }

    private void loop() {
        Pipeline pipe = null;
        try {
            boolean folder = file.isDirectory();
            source = folder ? new SeqReader(file) : new GifReader(file);
            pipe = new Pipeline(source, bg, opacity, MAX_CANVAS_W);
            LOG.warn("DynBG: source opened " + pipe.width() + "x" + pipe.height()
                    + ", frames=" + pipe.count() + ", sequence=" + folder);
            while (running) {
                Frame frame = pipe.next();
                while (running) {
                    if (queue.offer(frame, 60, TimeUnit.MILLISECONDS)) {
                        break;
                    }
                }
            }
        } catch (InterruptedException ignored) {
        } catch (Throwable t) {
            if (running) {
                LOG.warn("AniBG decode failed", t);
            }
        } finally {
            if (pipe != null) {
                pipe.close();
            }
            FrameSource s = source;
            if (s != null) {
                s.close();
            }
            source = null;
        }
    }
}
