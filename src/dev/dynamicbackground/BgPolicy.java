package dev.dynamicbackground;

import java.awt.Color;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

final class BgPolicy {

    static final BgPolicy NONE = new BgPolicy(-1, Collections.<Integer>emptySet(),
            Collections.<Integer, Color>emptyMap(), 0, 0);

    private final int bg;
    private final Set<Integer> skip;
    private final Map<Integer, Color> tint;
    private final int soft;
    private final int tolerance;

    BgPolicy(int bg, Set<Integer> skip, Map<Integer, Color> tint) {
        this(bg, skip, tint, 0, 0);
    }

    BgPolicy(int bg, Set<Integer> skip, Map<Integer, Color> tint, int soft, int tolerance) {
        this.bg = bg;
        this.skip = skip;
        this.tint = tint;
        this.soft = soft;
        this.tolerance = tolerance;
    }

    boolean hidden(Color c) {
        if (c == null) {
            return false;
        }
        int rgb = c.getRGB();
        return rgb == bg || skip.contains(rgb);
    }

    Color map(Color c) {
        if (c == null) {
            return null;
        }
        Color exact = tint.get(c.getRGB());
        if (exact != null) {
            return exact;
        }
        if (soft <= 0 || c.getAlpha() < 255) {
            return null;
        }
        int rgb = c.getRGB();
        if (Math.abs(((rgb >> 16) & 255) - ((bg >> 16) & 255)) > tolerance) {
            return null;
        }
        if (Math.abs(((rgb >> 8) & 255) - ((bg >> 8) & 255)) > tolerance) {
            return null;
        }
        if (Math.abs((rgb & 255) - (bg & 255)) > tolerance) {
            return null;
        }
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), soft);
    }

    BgPolicy withHidden(int rgb) {
        Set<Integer> wider = new HashSet<>(skip);
        wider.add(rgb);
        return new BgPolicy(bg, wider, tint, soft, tolerance);
    }
}
