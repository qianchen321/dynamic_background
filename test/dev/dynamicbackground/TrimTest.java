package dev.dynamicbackground;

import java.io.File;
import java.util.Arrays;

public final class TrimTest {

    public static void main(String[] args) throws Exception {
        File src = new File(args[0]);
        File outDir = new File(args[1]);
        outDir.mkdirs();

        GifDoc doc = GifDoc.load(src, 320);
        System.out.println("loaded: " + doc.width + "x" + doc.height
                + " frames=" + doc.count + " total=" + doc.durationMs() + "ms"
                + " thumbs=" + doc.thumbs.size());

        int from = Math.min(10, doc.count - 1);
        int to = Math.min(20, doc.count - 1);
        System.out.println("slice " + from + ".." + to + " = " + doc.durationMs(from, to) + "ms");

        File frames = new File(outDir, "frames");
        doc.exportFrames(from, to, frames);
        String[] written = frames.list();
        Arrays.sort(written);
        System.out.println("frames written=" + written.length
                + " first=" + written[0] + " last=" + written[written.length - 1]);

        File gif = new File(outDir, "sliced.gif");
        doc.exportGif(from, to, gif);
        System.out.println("gif written=" + gif.length() + " bytes");

        GifDoc back = GifDoc.load(gif, 160);
        System.out.println("reload: frames=" + back.count + " size=" + back.width + "x" + back.height
                + " total=" + back.durationMs() + "ms");
        back.close();
        doc.close();
    }
}
