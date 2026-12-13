package dev.dynamicbackground;

import java.awt.image.BufferedImage;
import java.io.IOException;

interface FrameSource extends AutoCloseable {

    int count();

    int width();

    int height();

    BufferedImage read(int index) throws IOException;

    @Override
    void close();
}
