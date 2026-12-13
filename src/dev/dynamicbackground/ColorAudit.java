package dev.dynamicbackground;

import com.intellij.openapi.diagnostic.Logger;

import java.awt.Color;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

final class ColorAudit {

    private static final Logger LOG = Logger.getInstance(ColorAudit.class);
    private static final Map<Integer, AtomicInteger> HITS = new ConcurrentHashMap<>();
    private static final AtomicInteger COUNT = new AtomicInteger();

    static volatile boolean enabled;

    private ColorAudit() {
    }

    static void record(Color c) {
        if (!enabled || c == null) {
            return;
        }
        HITS.computeIfAbsent(c.getRGB(), k -> new AtomicInteger()).incrementAndGet();
        if (COUNT.incrementAndGet() % 500 == 0) {
            dump();
        }
    }

    private static void dump() {
        HITS.entrySet().stream()
                .sorted((a, b) -> b.getValue().get() - a.getValue().get())
                .limit(8)
                .forEach(e -> {
                    int rgb = e.getKey();
                    LOG.warn(String.format("AniBG color #%06X  a=%d  x%d",
                            rgb & 0xFFFFFF, (rgb >>> 24) & 0xFF, e.getValue().get()));
                });
        HITS.clear();
    }
}
