package dev.dynamicbackground;

import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationActivationListener;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.editor.Editor;
import com.intellij.openapi.editor.EditorFactory;
import com.intellij.openapi.editor.colors.EditorColors;
import com.intellij.openapi.editor.colors.EditorColorsManager;
import com.intellij.openapi.editor.colors.EditorColorsScheme;
import com.intellij.openapi.editor.event.EditorFactoryEvent;
import com.intellij.openapi.editor.event.EditorFactoryListener;
import com.intellij.openapi.editor.ex.EditorEx;
import com.intellij.openapi.editor.impl.EditorComponentImpl;
import com.intellij.openapi.util.Disposer;
import com.intellij.openapi.wm.IdeFrame;
import com.intellij.ui.Graphics2DDelegate;
import com.intellij.util.ui.JBSwingUtilities;
import org.jetbrains.annotations.NotNull;

import javax.swing.*;
import java.awt.*;
import java.awt.event.AWTEventListener;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.management.ManagementFactory;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

public final class DynBgService implements Disposable {

    private static final Logger LOG = Logger.getInstance(DynBgService.class);
    private static final String CEF_PROP = "JBCefBrowser.instance";
    private static final AtomicBoolean CEF_NAME_LOGGED = new AtomicBoolean();
    private static final Set<String> HIDDEN_SEEN = Collections.synchronizedSet(new HashSet<>());

    static void noteHidden(String label, Color c) {
        if (label == null || HIDDEN_SEEN.size() > 120) {
            return;
        }
        if (HIDDEN_SEEN.add(label)) {
            LOG.warn("DynBG: hid fill in " + label + " #" + Integer.toHexString(c.getRGB() & 0xFFFFFF));
        }
    }
    private static final String CEF_CSS =
            "(function(){function paint(d){try{if(!d)return;"
                    + "var s=d.getElementById('dynbg-style');"
                    + "if(!s){s=d.createElement('style');s.id='dynbg-style';"
                    + "(d.head||d.documentElement).appendChild(s);}"
                    + "s.textContent='html,body,body>div,#root,.markdown-body{"
                    + "background:transparent!important;background-color:transparent!important}';"
                    + "d.documentElement.style.setProperty('background-color','transparent','important');"
                    + "if(d.body){d.body.style.setProperty('background-color','transparent','important');}"
                    + "}catch(e){}}"
                    + "paint(document);"
                    + "try{var f=document.querySelectorAll('iframe');"
                    + "for(var i=0;i<f.length;i++){try{paint(f[i].contentDocument);}catch(e){}}}catch(e){}"
                    + "})()";
    private static final AtomicBoolean HIT_ANY = new AtomicBoolean();
    private static final AtomicBoolean HIT_EDITOR = new AtomicBoolean();
    private static final AtomicBoolean FIRST_FRAME = new AtomicBoolean();

    private final DynBgSettings settings;
    private final Set<JComponent> editors = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Map<JComponent, BgPolicy> policyByEditor = Collections.synchronizedMap(new IdentityHashMap<>());
    private final AtomicBoolean installed = new AtomicBoolean();

    private volatile FrameEngine engine;
    private volatile Frame current;
    private BufferedImage scaled;
    private Frame scaledFor;
    private int schemeBgRgb = -1;
    private final Map<Object, Long> cefSeen = new WeakHashMap<>();
    private final Set<Object> cefLogged = Collections.newSetFromMap(new WeakHashMap<>());
    private long cefScanAt;

    private Timer ticker;
    private Disposable transformHandle;
    private AWTEventListener inputHook;

    private volatile long lastInputAt = System.currentTimeMillis();
    private volatile JComponent mainRoot;
    private volatile boolean appFocused = true;
    private volatile double cpuLoad;
    private long cpuStamp;

    public DynBgService() {
        settings = DynBgSettings.get();
    }

    public static DynBgService getInstance() {
        return ApplicationManager.getApplication().getService(DynBgService.class);
    }

    public void install() {
        if (!installed.compareAndSet(false, true)) {
            return;
        }
        LOG.warn("DynBG: install begin, enabled=" + settings.s().enabled + ", path=" + settings.s().path);
        transformHandle = JBSwingUtilities.addGlobalCGTransform(this::drawBackground);
        LOG.warn("DynBG: global transform registered");

        EditorFactory.getInstance().addEditorFactoryListener(new EditorFactoryListener() {
            @Override
            public void editorCreated(@NotNull EditorFactoryEvent event) {
                register(event.getEditor());
            }

            @Override
            public void editorReleased(@NotNull EditorFactoryEvent event) {
                JComponent c = event.getEditor().getContentComponent();
                editors.remove(c);
                policyByEditor.remove(c);
                JComponent gutter = gutterOf(event.getEditor());
                if (gutter != null) {
                    policyByEditor.remove(gutter);
                }
            }
        }, this);

        for (Editor editor : EditorFactory.getInstance().getAllEditors()) {
            register(editor);
        }
        LOG.warn("DynBG: editors registered = " + editors.size());

        ApplicationManager.getApplication().getMessageBus().connect(this)
                .subscribe(ApplicationActivationListener.TOPIC, new ApplicationActivationListener() {
                    @Override
                    public void applicationActivated(@NotNull IdeFrame ideFrame) {
                        appFocused = true;
                    }

                    @Override
                    public void applicationDeactivated(@NotNull IdeFrame ideFrame) {
                        appFocused = false;
                    }
                });

        inputHook = event -> lastInputAt = System.currentTimeMillis();
        Toolkit.getDefaultToolkit().addAWTEventListener(inputHook,
                AWTEvent.KEY_EVENT_MASK | AWTEvent.MOUSE_EVENT_MASK | AWTEvent.MOUSE_WHEEL_EVENT_MASK);

        reload();
        startTicker();
    }

    private void register(Editor editor) {
        JComponent component = editor.getContentComponent();
        if (!(component instanceof EditorComponentImpl)) {
            return;
        }
        BgPolicy policy = buildPolicy(editor);
        editors.add(component);
        policyByEditor.put(component, policy);
        JComponent gutter = gutterOf(editor);
        if (gutter != null) {
            Color own = gutter.getBackground();
            policyByEditor.put(gutter, own == null ? policy : policy.withHidden(own.getRGB()));
        }
    }

    private static JComponent gutterOf(Editor editor) {
        try {
            return editor instanceof EditorEx ? ((EditorEx) editor).getGutterComponentEx() : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static BgPolicy buildPolicy(Editor editor) {
        try {
            if (!(editor instanceof EditorEx)) {
                return BgPolicy.NONE;
            }
            EditorColorsScheme scheme = ((EditorEx) editor).getColorsScheme();
            if (scheme == null) {
                return BgPolicy.NONE;
            }
            Color bg = scheme.getDefaultBackground();
            Set<Integer> skip = new HashSet<>();
            putColor(skip, scheme.getColor(EditorColors.GUTTER_BACKGROUND));
            Map<Integer, Color> tint = new HashMap<>();
            putTint(tint, scheme.getColor(EditorColors.CARET_ROW_COLOR), 18);
            putTint(tint, scheme.getColor(EditorColors.SELECTION_BACKGROUND_COLOR), 120);
            return new BgPolicy(bg == null ? -1 : bg.getRGB(), skip, tint, 56, 30);
        } catch (Throwable t) {
            return BgPolicy.NONE;
        }
    }

    private static void putColor(Set<Integer> set, Color c) {
        if (c != null) {
            set.add(c.getRGB());
        }
    }

    private static void putTint(Map<Integer, Color> map, Color c, int alpha) {
        if (c == null) {
            return;
        }
        int a = Math.min(c.getAlpha(), alpha);
        map.put(c.getRGB(), new Color(c.getRed(), c.getGreen(), c.getBlue(), a));
    }

    private Graphics2D drawBackground(JComponent component, Graphics2D g) {
        if (HIT_ANY.compareAndSet(false, true)) {
            LOG.warn("DynBG: transform first hit, component=" + component.getClass().getName());
        }
        if (overlay(component)) {
            return g;
        }
        Frame frame = current;
        if (frame == null) {
            return g;
        }
        boolean editor = component instanceof EditorComponentImpl;
        boolean whole = settings.s().wholeWindow;
        if (!editor && !whole) {
            return g;
        }
        if (editor && HIT_EDITOR.compareAndSet(false, true)) {
            LOG.warn("DynBG: editor hit, size=" + component.getWidth() + "x" + component.getHeight());
        }
        if (!editor && !(SwingUtilities.getWindowAncestor(component) instanceof IdeFrame)) {
            return g;
        }
        Rectangle vr = component.getVisibleRect();
        if (vr.width <= 0 || vr.height <= 0) {
            return g;
        }
        softenCef(component);
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            if (whole) {
                JRootPane rp = SwingUtilities.getRootPane(component);
                if (rp == null) {
                    return g;
                }
                Point origin = SwingUtilities.convertPoint(component, vr.x, vr.y, rp);
                g2.translate(vr.x - origin.x, vr.y - origin.y);
                BufferedImage pre = prepared(frame, rp.getWidth(), rp.getHeight());
                if (pre != null) {
                    g2.drawImage(pre, 0, 0, null);
                } else {
                    drawCover(g2, frame.img, rp.getWidth(), rp.getHeight(), 0, 0);
                }
            } else {
                drawCover(g2, frame.img, vr.width, vr.height, vr.x, vr.y);
            }
        } finally {
            g2.dispose();
        }
        return new BgGraphics(g, resolvePolicy(component), component.getClass().getSimpleName());
    }

    private static void drawCover(Graphics2D g2, BufferedImage img, int tw, int th, int ox, int oy) {
        if (tw <= 0 || th <= 0) {
            return;
        }
        int iw = img.getWidth();
        int ih = img.getHeight();
        float[] d = coverRect(iw, ih, tw, th);
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g2.drawImage(img, new AffineTransform(
                d[2] / iw, 0f, 0f,
                d[3] / ih, ox + d[0], oy + d[1]), null);
    }

    private BufferedImage prepared(Frame frame, int w, int h) {
        if (w <= 0 || h <= 0) {
            return null;
        }
        BufferedImage buf = scaled;
        if (buf != null && scaledFor == frame && buf.getWidth() == w && buf.getHeight() == h) {
            return buf;
        }
        if (buf == null || buf.getWidth() != w || buf.getHeight() != h) {
            buf = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            scaled = buf;
        }
        Graphics2D g = buf.createGraphics();
        try {
            drawCover(g, frame.img, w, h, 0, 0);
        } finally {
            g.dispose();
        }
        scaledFor = frame;
        return buf;
    }

    private BgPolicy resolvePolicy(JComponent component) {
        BgPolicy cached = policyByEditor.get(component);
        if (cached != null) {
            return cached;
        }
        Color c = component.getBackground();
        int own = c != null ? c.getRGB() : schemeBgRgb;
        Set<Integer> skip = schemeBgRgb < 0
                ? Collections.<Integer>emptySet()
                : Collections.singleton(schemeBgRgb);
        int soft = 56;
        return new BgPolicy(own, skip, Collections.<Integer, Color>emptyMap(), soft, 30);
    }

    private static boolean overlay(Component c) {
        Component child = c;
        for (int i = 0; i < 12 && c != null; i++) {
            String n = c.getClass().getName();
            if (n.contains("Balloon") || n.contains("Notification") || n.contains("Tooltip")
                    || n.contains("Popup") || n.contains("Toast")) {
                return true;
            }
            if (c instanceof JLayeredPane) {
                return ((JLayeredPane) c).getLayer(child) >= JLayeredPane.POPUP_LAYER;
            }
            child = c;
            c = c.getParent();
        }
        return false;
    }

    private void softenCef(JComponent component) {
        Container p = component;
        for (int i = 0; i < 10 && p != null; i++, p = p.getParent()) {
            if (!(p instanceof JComponent)) {
                continue;
            }
            Object cef = cefOf((JComponent) p);
            if (cef != null) {
                injectCefCss(cef);
                return;
            }
        }
    }

    private void scanCef() {
        long now = System.currentTimeMillis();
        if (now - cefScanAt < 1000) {
            return;
        }
        cefScanAt = now;
        walkCef(mainRoot(), 0);
    }

    private void walkCef(Component c, int depth) {
        if (c == null || depth > 14) {
            return;
        }
        if (c instanceof JComponent) {
            Object cef = cefOf((JComponent) c);
            if (cef != null) {
                injectCefCss(cef);
            } else if (CEF_NAME_LOGGED.compareAndSet(false, true)
                    && c.getClass().getName().contains("Cef")) {
                LOG.warn("DynBG: cef-ish component without instance, " + c.getClass().getName());
            }
        }
        if (c instanceof Container) {
            for (Component k : ((Container) c).getComponents()) {
                walkCef(k, depth + 1);
            }
        }
    }

    private static Object cefOf(JComponent c) {
        Object browser = c.getClientProperty(CEF_PROP);
        if (browser == null) {
            return null;
        }
        try {
            return browser.getClass().getMethod("getCefBrowser").invoke(browser);
        } catch (Throwable t) {
            return null;
        }
    }

    private void injectCefCss(Object cef) {
        long now = System.currentTimeMillis();
        Long last = cefSeen.get(cef);
        if (last != null && now - last < 1000) {
            return;
        }
        cefSeen.put(cef, now);
        try {
            String url = (String) cef.getClass().getMethod("getURL").invoke(cef);
            if (url == null || url.isEmpty() || "about:blank".equals(url)) {
                return;
            }
            cef.getClass().getMethod("executeJavaScript", String.class, String.class, int.class)
                    .invoke(cef, CEF_CSS, url, 0);
            if (cefLogged.add(cef)) {
                LOG.warn("DynBG: cef page touched, url=" + url);
            }
        } catch (Throwable t) {
            if (cefLogged.add(cef)) {
                LOG.warn("DynBG: cef inject failed", t);
            }
        }
    }

    private static float[] coverRect(int imgW, int imgH, int compW, int compH) {
        float s = Math.max((float) compW / imgW, (float) compH / imgH);
        float dw = imgW * s;
        float dh = imgH * s;
        return new float[]{(compW - dw) / 2f, (compH - dh) / 2f, dw, dh};
    }

    public void reload() {
        settings.clamp();
        FrameEngine old = engine;
        engine = null;
        current = null;
        scaled = null;
        scaledFor = null;
        if (old != null) {
            old.stop();
        }

        DynBgSettings.S s = settings.s();
        Color schemeBg = EditorColorsManager.getInstance().getGlobalScheme().getDefaultBackground();
        if (schemeBg == null) {
            schemeBg = Color.BLACK;
        }
        ColorAudit.enabled = s.debugColors;
        schemeBgRgb = schemeBg.getRGB();
        LOG.warn("DynBG: reload enabled=" + s.enabled + ", path=[" + s.path + "], exists="
                + (!s.path.isEmpty() && new File(s.path).exists()) + ", bg=" + schemeBg);
        if (s.enabled && !s.path.isEmpty()) {
            File file = new File(s.path);
            if (file.exists()) {
                FrameEngine fresh = new FrameEngine(file, s.opacity, schemeBg);
                engine = fresh;
                fresh.start();
            } else {
                LOG.warn("DynBG: path not found " + s.path);
            }
        }
        repaintEditors();
        restartTicker();
    }

    private void restartTicker() {
        int fps = Math.max(1, Math.min(30, settings.s().fps));
        if (ticker == null) {
            ticker = new Timer(1000 / fps, e -> tick());
            ticker.setCoalesce(true);
            ticker.start();
        } else {
            ticker.setDelay(1000 / fps);
        }
    }

    private void startTicker() {
        restartTicker();
    }

    private void tick() {
        if (settings.s().enabled && settings.s().wholeWindow) {
            scanCef();
        }
        if (!allowed()) {
            return;
        }
        FrameEngine e = engine;
        if (e == null) {
            return;
        }
        Frame frame = e.poll();
        if (frame == null) {
            return;
        }
        current = frame;
        if (FIRST_FRAME.compareAndSet(false, true)) {
            LOG.warn("DynBG: first frame live, canvas=" + frame.img.getWidth() + "x" + frame.img.getHeight()
                    + ", dirty=" + frame.empty() + ", editors=" + editors.size());
        }
        if (frame.empty()) {
            return;
        }
        repaintRegion(frame);
    }

    private boolean allowed() {
        DynBgSettings.S s = settings.s();
        if (!s.enabled || !appFocused) {
            return false;
        }
        if (s.idlePause && System.currentTimeMillis() - lastInputAt < s.idleDelayMs) {
            return false;
        }
        return !s.cpuGuard || systemLoad() <= s.cpuCeiling;
    }

    private double systemLoad() {
        long now = System.currentTimeMillis();
        if (now - cpuStamp > 700) {
            cpuStamp = now;
            try {
                java.lang.management.OperatingSystemMXBean os = ManagementFactory.getOperatingSystemMXBean();
                if (os instanceof com.sun.management.OperatingSystemMXBean) {
                    double v = ((com.sun.management.OperatingSystemMXBean) os).getSystemCpuLoad();
                    if (v >= 0) {
                        cpuLoad = v;
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return cpuLoad;
    }

    private void repaintRegion(Frame frame) {
        int iw = frame.img.getWidth();
        int ih = frame.img.getHeight();
        if (settings.s().wholeWindow) {
            JComponent root = mainRoot();
            if (root != null) {
                int rw = root.getWidth();
                int rh = root.getHeight();
                if (rw > 0 && rh > 0) {
                    float[] d = coverRect(iw, ih, rw, rh);
                    int x = (int) (d[0] + frame.dx * d[2]) - 2;
                    int y = (int) (d[1] + frame.dy * d[3]) - 2;
                    int w = (int) Math.ceil(frame.dw * d[2]) + 4;
                    int h = (int) Math.ceil(frame.dh * d[3]) + 4;
                    Rectangle r = new Rectangle(x, y, w, h).intersection(new Rectangle(0, 0, rw, rh));
                    if (r.width > 0 && r.height > 0) {
                        root.repaint(r.x, r.y, r.width, r.height);
                    }
                }
            }
            return;
        }
        for (JComponent c : editors) {
            if (!c.isShowing()) {
                continue;
            }
            Rectangle vr = c.getVisibleRect();
            if (vr.width <= 0 || vr.height <= 0) {
                continue;
            }
            float[] d = coverRect(iw, ih, vr.width, vr.height);
            int x = vr.x + (int) (d[0] + frame.dx * d[2]) - 2;
            int y = vr.y + (int) (d[1] + frame.dy * d[3]) - 2;
            int w = (int) Math.ceil(frame.dw * d[2]) + 4;
            int h = (int) Math.ceil(frame.dh * d[3]) + 4;
            Rectangle r = new Rectangle(x, y, w, h).intersection(new Rectangle(0, 0, c.getWidth(), c.getHeight()));
            if (r.width > 0 && r.height > 0) {
                c.repaint(r.x, r.y, r.width, r.height);
            }
        }
    }

    private JComponent mainRoot() {
        JComponent cached = mainRoot;
        if (cached != null && cached.isShowing()) {
            return cached;
        }
        JComponent found = null;
        for (JComponent c : editors) {
            JRootPane rp = SwingUtilities.getRootPane(c);
            if (rp != null) {
                found = rp;
                break;
            }
        }
        mainRoot = found;
        return found;
    }

    public void repaintEditors() {
        for (JComponent c : editors) {
            c.repaint();
        }
    }

    @Override
    public void dispose() {
        if (ticker != null) {
            ticker.stop();
            ticker = null;
        }
        if (inputHook != null) {
            try {
                Toolkit.getDefaultToolkit().removeAWTEventListener(inputHook);
            } catch (Throwable ignored) {
            }
            inputHook = null;
        }
        FrameEngine e = engine;
        if (e != null) {
            e.stop();
            engine = null;
        }
        current = null;
        editors.clear();
        if (transformHandle != null) {
            Disposer.dispose(transformHandle);
            transformHandle = null;
        }
    }

    private static final class BgGraphics extends Graphics2DDelegate {

        private final BgPolicy policy;
        private final String label;
        private Color restore;

        BgGraphics(Graphics2D delegate, BgPolicy policy, String label) {
            super(delegate);
            this.policy = policy;
            this.label = label;
        }

        private boolean allow() {
            Color c = getColor();
            if (c == null) {
                return true;
            }
            ColorAudit.record(c);
            if (policy.hidden(c)) {
                noteHidden(label, c);
                return false;
            }
            Color rep = policy.map(c);
            if (rep != null) {
                super.setColor(rep);
                restore = c;
            }
            return true;
        }

        private void done() {
            if (restore != null) {
                super.setColor(restore);
                restore = null;
            }
        }

        @Override
        public void fillRect(int x, int y, int w, int h) {
            if (allow()) {
                super.fillRect(x, y, w, h);
                done();
            }
        }

        @Override
        public void fill(Shape s) {
            if (allow()) {
                super.fill(s);
                done();
            }
        }

        @Override
        public void fillOval(int x, int y, int w, int h) {
            if (allow()) {
                super.fillOval(x, y, w, h);
                done();
            }
        }

        @Override
        public void fillRoundRect(int x, int y, int w, int h, int aw, int ah) {
            if (allow()) {
                super.fillRoundRect(x, y, w, h, aw, ah);
                done();
            }
        }

        @Override
        public void fillArc(int x, int y, int w, int h, int start, int extent) {
            if (allow()) {
                super.fillArc(x, y, w, h, start, extent);
                done();
            }
        }

        @Override
        public void fillPolygon(int[] xs, int[] ys, int n) {
            if (allow()) {
                super.fillPolygon(xs, ys, n);
                done();
            }
        }

        @Override
        public void fillPolygon(Polygon p) {
            if (allow()) {
                super.fillPolygon(p);
                done();
            }
        }

        @Override
        public void clearRect(int x, int y, int w, int h) {
            if (allow()) {
                super.clearRect(x, y, w, h);
                done();
            }
        }

        @Override
        public Graphics create() {
            return new BgGraphics((Graphics2D) super.create(), policy, label);
        }
    }
}
