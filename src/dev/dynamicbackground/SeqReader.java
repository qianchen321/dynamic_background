package dev.dynamicbackground;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.FileImageInputStream;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Iterator;

final class SeqReader implements FrameSource {

    private static final Comparator<File> NATURAL = (a, b) -> natural(a.getName(), b.getName());

    private final File[] files;
    private final int width;
    private final int height;

    private ImageReader reader;
    private ImageInputStream input;
    private String format;

    SeqReader(File dir) throws IOException {
        File[] found = dir.listFiles(f -> f.isFile() && format(f.getName()) != null);
        if (found == null || found.length == 0) {
            throw new IOException("no image frames in " + dir);
        }
        Arrays.sort(found, NATURAL);
        int w = 0;
        int h = 0;
        for (File f : found) {
            int[] dim = header(f);
            if (dim != null) {
                w = dim[0];
                h = dim[1];
                break;
            }
        }
        if (w <= 0 || h <= 0) {
            throw new IOException("no readable frame header in " + dir);
        }
        files = found;
        width = w;
        height = h;
    }

    @Override
    public int count() {
        return files.length;
    }

    @Override
    public int width() {
        return width;
    }

    @Override
    public int height() {
        return height;
    }

    @Override
    public synchronized BufferedImage read(int index) throws IOException {
        int n = files.length;
        IOException last = null;
        for (int i = 0; i < n; i++) {
            try {
                return decode(files[Math.floorMod(index + i, n)]);
            } catch (IOException e) {
                last = e;
            }
        }
        throw last == null ? new IOException("empty sequence") : last;
    }

    private BufferedImage decode(File f) throws IOException {
        String fmt = format(f.getName());
        if (fmt == null) {
            throw new IOException("unsupported " + f.getName());
        }
        if (reader == null || !fmt.equals(format)) {
            disposeReader();
            Iterator<ImageReader> it = ImageIO.getImageReadersByFormatName(fmt);
            if (!it.hasNext()) {
                throw new IOException("no reader for " + fmt);
            }
            reader = it.next();
            format = fmt;
        }
        ImageInputStream fresh = new FileImageInputStream(f);
        reader.setInput(fresh, true, true);
        ImageInputStream stale = input;
        input = fresh;
        closeQuietly(stale);
        BufferedImage img = reader.read(0);
        if (img == null) {
            throw new IOException("cannot decode " + f.getName());
        }
        return img;
    }

    private void disposeReader() {
        if (reader != null) {
            try {
                reader.dispose();
            } catch (Throwable ignored) {
            }
            reader = null;
        }
        closeQuietly(input);
        input = null;
        format = null;
    }

    @Override
    public void close() {
        disposeReader();
    }

    private static int[] header(File f) {
        ImageInputStream in = null;
        ImageReader r = null;
        try {
            in = ImageIO.createImageInputStream(f);
            if (in == null) {
                return null;
            }
            Iterator<ImageReader> it = ImageIO.getImageReaders(in);
            if (!it.hasNext()) {
                return null;
            }
            r = it.next();
            r.setInput(in, true, true);
            int w = r.getWidth(0);
            int h = r.getHeight(0);
            return w > 0 && h > 0 ? new int[]{w, h} : null;
        } catch (Exception e) {
            return null;
        } finally {
            if (r != null) {
                r.dispose();
            }
            closeQuietly(in);
        }
    }

    private static String format(String name) {
        String n = name.toLowerCase();
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) {
            return "jpeg";
        }
        if (n.endsWith(".png")) {
            return "png";
        }
        if (n.endsWith(".bmp")) {
            return "bmp";
        }
        return null;
    }

    private static void closeQuietly(ImageInputStream in) {
        if (in == null) {
            return;
        }
        try {
            in.close();
        } catch (Throwable ignored) {
        }
    }

    private static int natural(String a, String b) {
        int i = 0;
        int j = 0;
        while (i < a.length() && j < b.length()) {
            char ca = a.charAt(i);
            char cb = b.charAt(j);
            if (digit(ca) && digit(cb)) {
                int si = i;
                int sj = j;
                while (i < a.length() && digit(a.charAt(i))) i++;
                while (j < b.length() && digit(b.charAt(j))) j++;
                String na = strip(a.substring(si, i));
                String nb = strip(b.substring(sj, j));
                if (na.length() != nb.length()) {
                    return na.length() - nb.length();
                }
                int c = na.compareTo(nb);
                if (c != 0) {
                    return c;
                }
            } else {
                char la = Character.toLowerCase(ca);
                char lb = Character.toLowerCase(cb);
                if (la != lb) {
                    return la - lb;
                }
                i++;
                j++;
            }
        }
        return (a.length() - i) - (b.length() - j);
    }

    private static String strip(String s) {
        int k = 0;
        while (k < s.length() - 1 && s.charAt(k) == '0') k++;
        return s.substring(k);
    }

    private static boolean digit(char c) {
        return c >= '0' && c <= '9';
    }
}
