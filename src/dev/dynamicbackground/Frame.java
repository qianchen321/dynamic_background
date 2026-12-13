package dev.dynamicbackground;

import java.awt.image.BufferedImage;

final class Frame {

    static final float[] FULL = {0f, 0f, 1f, 1f};
    static final float[] NONE = {0f, 0f, 0f, 0f};

    final BufferedImage img;
    final float dx;
    final float dy;
    final float dw;
    final float dh;

    Frame(BufferedImage img, float[] r) {
        this.img = img;
        this.dx = r[0];
        this.dy = r[1];
        this.dw = r[2];
        this.dh = r[3];
    }

    boolean empty() {
        return dw <= 0f || dh <= 0f;
    }
}
