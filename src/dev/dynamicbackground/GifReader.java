package dev.dynamicbackground;

import org.w3c.dom.Node;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.stream.ImageInputStream;
import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Iterator;

final class GifReader implements FrameSource {

    private final ImageReader reader;
    private final ImageInputStream in;
    final int count;
    final int srcW;
    final int srcH;

    private final BufferedImage canvas;
    private BufferedImage snapshot;

    private int nextFrame;
    private int prevDisposal;
    private int prevX;
    private int prevY;
    private int prevW;
    private int prevH;

    GifReader(File file) throws IOException {
        InputStream fin = new BufferedInputStream(new FileInputStream(file), 1 << 16);
        in = ImageIO.createImageInputStream(fin);
        if (in == null) {
            fin.close();
            throw new IOException("cannot open stream");
        }
        Iterator<ImageReader> it = ImageIO.getImageReadersByFormatName("gif");
        if (!it.hasNext()) {
            in.close();
            throw new IOException("no gif reader");
        }
        reader = it.next();
        reader.setInput(in, false, false);
        count = reader.getNumImages(true);
        if (count <= 0) {
            throw new IOException("empty gif");
        }
        srcW = reader.getWidth(0);
        srcH = reader.getHeight(0);
        canvas = new BufferedImage(srcW, srcH, BufferedImage.TYPE_INT_ARGB);
    }

    @Override
    public int count() {
        return count;
    }

    @Override
    public int width() {
        return srcW;
    }

    @Override
    public int height() {
        return srcH;
    }

    @Override
    public synchronized BufferedImage read(int index) throws IOException {
        if (index < nextFrame) {
            reset();
        }
        if (index == 0) {
            reset();
        }
        while (nextFrame <= index) {
            decodeOne(nextFrame);
            nextFrame++;
        }
        return canvas;
    }

    private void reset() {
        Graphics2D g = canvas.createGraphics();
        g.setComposite(AlphaComposite.Clear);
        g.fillRect(0, 0, srcW, srcH);
        g.dispose();
        snapshot = null;
        nextFrame = 0;
        prevDisposal = 0;
        prevX = 0;
        prevY = 0;
        prevW = 0;
        prevH = 0;
    }

    private void decodeOne(int i) throws IOException {
        int x = 0;
        int y = 0;
        int disposal = 0;
        IIOMetadata meta = reader.getImageMetadata(i);
        Node root = meta.getAsTree("javax_imageio_gif_image_1.0");
        for (Node n = root.getFirstChild(); n != null; n = n.getNextSibling()) {
            String name = n.getNodeName();
            if ("ImageDescriptor".equals(name)) {
                x = intAttr(n, "imageLeftPosition");
                y = intAttr(n, "imageTopPosition");
            } else if ("GraphicControlExtension".equals(name)) {
                Node dm = n.getAttributes() == null ? null : n.getAttributes().getNamedItem("disposalMethod");
                disposal = disposalOf(dm == null ? "" : dm.getNodeValue());
            }
        }

        if (prevDisposal == 3 && snapshot != null) {
            Graphics2D g = canvas.createGraphics();
            g.setComposite(AlphaComposite.Src);
            g.drawImage(snapshot, 0, 0, null);
            g.dispose();
        } else if (prevDisposal == 2) {
            clearRect(prevX, prevY, prevW, prevH);
        }

        if (disposal == 3) {
            snapshot = copyCanvas();
        }

        BufferedImage frame = reader.read(i);
        Graphics2D g = canvas.createGraphics();
        g.setComposite(AlphaComposite.SrcOver);
        g.drawImage(frame, x, y, null);
        g.dispose();

        prevDisposal = disposal;
        prevX = x;
        prevY = y;
        prevW = frame.getWidth();
        prevH = frame.getHeight();
    }

    private void clearRect(int x, int y, int w, int h) {
        if (w <= 0 || h <= 0) {
            return;
        }
        Graphics2D g = canvas.createGraphics();
        g.setComposite(AlphaComposite.Clear);
        g.fillRect(x, y, w, h);
        g.dispose();
    }

    private BufferedImage copyCanvas() {
        BufferedImage copy = new BufferedImage(srcW, srcH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = copy.createGraphics();
        g.setComposite(AlphaComposite.Src);
        g.drawImage(canvas, 0, 0, null);
        g.dispose();
        return copy;
    }

    private static int intAttr(Node n, String name) {
        Node a = n.getAttributes() == null ? null : n.getAttributes().getNamedItem(name);
        if (a == null) {
            return 0;
        }
        try {
            return Integer.parseInt(a.getNodeValue().trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static int disposalOf(String v) {
        if (v == null) {
            return 0;
        }
        switch (v.trim()) {
            case "none":
            case "doNotDispose":
                return 1;
            case "restoreToBackgroundColor":
                return 2;
            case "restoreToPrevious":
                return 3;
            default:
                return 0;
        }
    }

    @Override
    public void close() {
        try {
            reader.dispose();
        } catch (Throwable ignored) {
        }
        try {
            in.close();
        } catch (Throwable ignored) {
        }
    }
}
