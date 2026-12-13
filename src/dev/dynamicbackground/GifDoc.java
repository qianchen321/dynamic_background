package dev.dynamicbackground;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

final class GifDoc implements AutoCloseable {

    final File file;
    final int width;
    final int height;
    final int count;
    final int[] delays;
    final List<BufferedImage> thumbs;

    private GifDoc(File file, int width, int height, int count, int[] delays, List<BufferedImage> thumbs) {
        this.file = file;
        this.width = width;
        this.height = height;
        this.count = count;
        this.delays = delays;
        this.thumbs = thumbs;
    }

    static GifDoc load(File file, int thumbWidth) throws IOException {
        int[] delays = readDelays(file);
        List<BufferedImage> thumbs = new ArrayList<>();
        try (GifReader reader = new GifReader(file)) {
            int n = reader.count();
            int tw = Math.min(thumbWidth, reader.width());
            int th = Math.max(1, Math.round((float) reader.height() * tw / reader.width()));
            for (int i = 0; i < n; i++) {
                thumbs.add(scale(reader.read(i), tw, th));
            }
            int[] fixed = new int[n];
            for (int i = 0; i < n; i++) {
                fixed[i] = i < delays.length && delays[i] > 0 ? delays[i] : 100;
            }
            return new GifDoc(file, reader.width(), reader.height(), n, fixed, thumbs);
        }
    }

    int durationMs() {
        int total = 0;
        for (int d : delays) {
            total += d;
        }
        return total;
    }

    int durationMs(int from, int to) {
        int total = 0;
        for (int i = from; i <= to && i < count; i++) {
            total += delays[i];
        }
        return total;
    }

    void exportFrames(int from, int to, File dir) throws IOException {
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("cannot create " + dir);
        }
        try (GifReader reader = new GifReader(file)) {
            int written = 0;
            for (int i = 0; i <= to && i < reader.count(); i++) {
                BufferedImage img = reader.read(i);
                if (i < from) {
                    continue;
                }
                ImageIO.write(img, "png", new File(dir, String.format("f%03d.png", written)));
                written++;
            }
        }
    }

    void exportGif(int from, int to, File target) throws IOException {
        Iterator<ImageWriter> it = ImageIO.getImageWritersByFormatName("gif");
        if (!it.hasNext()) {
            throw new IOException("no gif writer");
        }
        ImageWriter writer = it.next();
        ImageTypeSpecifier spec = ImageTypeSpecifier.createFromBufferedImageType(BufferedImage.TYPE_INT_RGB);
        try (ImageOutputStream out = ImageIO.createImageOutputStream(target);
             GifReader reader = new GifReader(file)) {
            writer.setOutput(out);
            writer.prepareWriteSequence(null);
            for (int i = 0; i <= to && i < reader.count(); i++) {
                BufferedImage img = reader.read(i);
                if (i < from) {
                    continue;
                }
                IIOMetadata meta = writer.getDefaultImageMetadata(spec, writer.getDefaultWriteParam());
                applyGifMeta(meta, delays[i], i == from);
                writer.writeToSequence(new IIOImage(toRgb(img), null, meta), writer.getDefaultWriteParam());
            }
            writer.endWriteSequence();
        } finally {
            writer.dispose();
        }
    }

    private static void applyGifMeta(IIOMetadata meta, int delayMs, boolean first) {
        String format = meta.getNativeMetadataFormatName();
        try {
            IIOMetadataNode root = (IIOMetadataNode) meta.getAsTree(format);
            IIOMetadataNode gce = child(root, "GraphicControlExtension");
            gce.setAttribute("delayTime", String.valueOf(Math.max(2, delayMs / 10)));
            if (first) {
                IIOMetadataNode apps = child(root, "ApplicationExtensions");
                IIOMetadataNode loop = new IIOMetadataNode("ApplicationExtension");
                loop.setAttribute("applicationID", "NETSCAPE");
                loop.setAttribute("authenticationCode", "2.0");
                loop.setUserObject(new byte[]{1, 0, 0});
                apps.appendChild(loop);
            }
            meta.setFromTree(format, root);
        } catch (Exception ignored) {
        }
    }

    private static IIOMetadataNode child(IIOMetadataNode root, String name) {
        for (int i = 0; i < root.getLength(); i++) {
            if (name.equalsIgnoreCase(root.item(i).getNodeName())) {
                return (IIOMetadataNode) root.item(i);
            }
        }
        IIOMetadataNode node = new IIOMetadataNode(name);
        root.appendChild(node);
        return node;
    }

    private static BufferedImage toRgb(BufferedImage src) {
        if (src.getType() == BufferedImage.TYPE_INT_RGB) {
            return src;
        }
        BufferedImage out = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            g.drawImage(src, 0, 0, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    private static BufferedImage scale(BufferedImage src, int w, int h) {
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(src, 0, 0, w, h, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    private static int[] readDelays(File file) {
        ImageReader reader = null;
        ImageInputStream in = null;
        try {
            in = ImageIO.createImageInputStream(file);
            if (in == null) {
                return new int[0];
            }
            Iterator<ImageReader> it = ImageIO.getImageReaders(in);
            if (!it.hasNext()) {
                return new int[0];
            }
            reader = it.next();
            reader.setInput(in, false, false);
            int n = reader.getNumImages(true);
            int[] out = new int[n];
            for (int i = 0; i < n; i++) {
                out[i] = delayOf(reader, i);
            }
            return out;
        } catch (Exception e) {
            return new int[0];
        } finally {
            if (reader != null) {
                reader.dispose();
            }
            if (in != null) {
                try {
                    in.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    private static int delayOf(ImageReader reader, int index) {
        try {
            IIOMetadata meta = reader.getImageMetadata(index);
            org.w3c.dom.Node root = meta.getAsTree("javax_imageio_gif_image_1.0");
            for (org.w3c.dom.Node n = root.getFirstChild(); n != null; n = n.getNextSibling()) {
                if ("GraphicControlExtension".equals(n.getNodeName()) && n.getAttributes() != null) {
                    org.w3c.dom.Node d = n.getAttributes().getNamedItem("delayTime");
                    if (d != null) {
                        return Math.max(20, Integer.parseInt(d.getNodeValue().trim()) * 10);
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return 100;
    }

    @Override
    public void close() {
        thumbs.clear();
    }
}
