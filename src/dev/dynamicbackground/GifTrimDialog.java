package dev.dynamicbackground;

import javax.swing.*;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.List;

public final class GifTrimDialog extends JDialog {

    private enum Stage { IDLE, LOADING, EXPORTING }

    private final JLabel pathLabel = new JLabel("No file selected");
    private final JLabel infoLabel = new JLabel(" ");
    private final JLabel rangeLabel = new JLabel(" ");
    private final PreviewPanel preview = new PreviewPanel();
    private final JSlider startSlider = new JSlider(0, 1, 0);
    private final JSlider endSlider = new JSlider(0, 1, 1);
    private final JButton playButton = new JButton("Pause");
    private final JButton framesButton = new JButton("Export frames");
    private final JButton gifButton = new JButton("Export GIF");
    private final JProgressBar progress = new JProgressBar();
    private final Timer timer = new Timer(100, e -> advance());

    private GifDoc doc;
    private Stage stage = Stage.IDLE;
    private int current;
    private boolean adjusting;

    private GifTrimDialog(Window owner) {
        super(owner, "Trim GIF", ModalityType.APPLICATION_MODAL);
        buildUi();
        setSize(760, 620);
        setLocationRelativeTo(owner);
        updateEnabled();
    }

    static void open(Component parent) {
        Window owner = parent == null ? null : SwingUtilities.getWindowAncestor(parent);
        new GifTrimDialog(owner).setVisible(true);
    }

    private void buildUi() {
        JPanel root = new JPanel(new BorderLayout(12, 12));
        root.setBorder(BorderFactory.createEmptyBorder(14, 14, 14, 14));

        JPanel top = new JPanel(new BorderLayout(8, 6));
        JButton choose = new JButton("Choose GIF…");
        choose.addActionListener(e -> chooseFile());
        top.add(choose, BorderLayout.WEST);
        top.add(pathLabel, BorderLayout.CENTER);
        JPanel topRight = new JPanel(new BorderLayout(8, 2));
        topRight.add(infoLabel, BorderLayout.NORTH);
        topRight.add(rangeLabel, BorderLayout.SOUTH);
        top.add(topRight, BorderLayout.SOUTH);
        root.add(top, BorderLayout.NORTH);

        JPanel center = new JPanel(new BorderLayout(8, 8));
        preview.setPreferredSize(new Dimension(640, 360));
        center.add(preview, BorderLayout.CENTER);

        JPanel sliders = new JPanel();
        sliders.setLayout(new BoxLayout(sliders, BoxLayout.Y_AXIS));
        sliders.add(labeled("Start", startSlider));
        sliders.add(labeled("End", endSlider));
        center.add(sliders, BorderLayout.SOUTH);
        root.add(center, BorderLayout.CENTER);

        JPanel bottom = new JPanel(new BorderLayout(8, 8));
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.add(playButton);
        buttons.add(framesButton);
        buttons.add(gifButton);
        JButton close = new JButton("Close");
        close.addActionListener(e -> dispose());
        buttons.add(close);
        bottom.add(buttons, BorderLayout.EAST);
        progress.setVisible(false);
        progress.setIndeterminate(true);
        bottom.add(progress, BorderLayout.CENTER);
        root.add(bottom, BorderLayout.SOUTH);

        playButton.addActionListener(e -> togglePlay());
        framesButton.addActionListener(e -> exportFrames());
        gifButton.addActionListener(e -> exportGif());

        startSlider.addChangeListener(e -> onRangeChanged(startSlider, endSlider));
        endSlider.addChangeListener(e -> onRangeChanged(endSlider, startSlider));

        setContentPane(root);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                timer.stop();
            }
        });
    }

    private JComponent labeled(String text, JSlider slider) {
        JPanel p = new JPanel(new BorderLayout(8, 0));
        p.setBorder(BorderFactory.createEmptyBorder(2, 0, 2, 0));
        JLabel l = new JLabel(text);
        l.setPreferredSize(new Dimension(56, 22));
        p.add(l, BorderLayout.WEST);
        p.add(slider, BorderLayout.CENTER);
        return p;
    }

    private void chooseFile() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Choose a GIF");
        chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter("GIF images (*.gif)", "gif"));
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        load(chooser.getSelectedFile());
    }

    private void load(File file) {
        timer.stop();
        if (doc != null) {
            doc.close();
            doc = null;
        }
        pathLabel.setText(file.getAbsolutePath());
        stage = Stage.LOADING;
        updateEnabled();
        progress.setVisible(true);
        new Thread(() -> {
            try {
                GifDoc loaded = GifDoc.load(file, 480);
                SwingUtilities.invokeLater(() -> onLoaded(loaded));
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    stage = Stage.IDLE;
                    progress.setVisible(false);
                    updateEnabled();
                    JOptionPane.showMessageDialog(this, "Failed to load: " + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
                });
            }
        }, "DynBG-gif-load").start();
    }

    private void onLoaded(GifDoc loaded) {
        doc = loaded;
        stage = Stage.IDLE;
        progress.setVisible(false);
        adjusting = true;
        startSlider.setMaximum(doc.count - 1);
        endSlider.setMaximum(doc.count - 1);
        startSlider.setValue(0);
        endSlider.setValue(doc.count - 1);
        adjusting = false;
        current = 0;
        infoLabel.setText(doc.width + " × " + doc.height + " · " + doc.count + " frames · "
                + String.format("%.2f", doc.durationMs() / 1000.0) + " s total");
        updateRange();
        preview.setImage(doc.thumbs.isEmpty() ? null : doc.thumbs.get(0));
        updateEnabled();
        timer.start();
    }

    private void onRangeChanged(JSlider moved, JSlider other) {
        if (adjusting) {
            return;
        }
        adjusting = true;
        if (moved == startSlider && startSlider.getValue() > endSlider.getValue()) {
            endSlider.setValue(startSlider.getValue());
        } else if (moved == endSlider && endSlider.getValue() < startSlider.getValue()) {
            startSlider.setValue(endSlider.getValue());
        }
        adjusting = false;
        current = Math.max(startSlider.getValue(), Math.min(current, endSlider.getValue()));
        updateRange();
        playCurrent();
    }

    private void updateRange() {
        if (doc == null) {
            rangeLabel.setText(" ");
            return;
        }
        int from = startSlider.getValue();
        int to = endSlider.getValue();
        rangeLabel.setText("Selected " + (to - from + 1) + " frames · "
                + String.format("%.2f", doc.durationMs(from, to) / 1000.0) + " s");
    }

    private void togglePlay() {
        if (timer.isRunning()) {
            timer.stop();
            playButton.setText("Play");
        } else {
            timer.start();
            playButton.setText("Pause");
        }
    }

    private int delayOf(int index) {
        if (doc == null || index < 0 || index >= doc.count) {
            return 100;
        }
        return Math.max(20, doc.delays[index]);
    }

    private void advance() {
        if (doc == null) {
            return;
        }
        int from = startSlider.getValue();
        int to = endSlider.getValue();
        if (to <= from) {
            playCurrent();
            return;
        }
        current = current >= to ? from : current + 1;
        playCurrent();
        timer.setDelay(delayOf(current));
        timer.setInitialDelay(delayOf(current));
    }

    private void playCurrent() {
        if (doc == null || doc.thumbs.isEmpty()) {
            return;
        }
        List<BufferedImage> t = doc.thumbs;
        preview.setImage(t.get(Math.max(0, Math.min(current, t.size() - 1))));
    }

    private void exportFrames() {
        if (doc == null || stage != Stage.IDLE) {
            return;
        }
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Choose an export folder");
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File target = chooser.getSelectedFile();
        int from = startSlider.getValue();
        int to = endSlider.getValue();
        runExport("Exporting frames…", () -> doc.exportFrames(from, to, target), () -> {
            int answer = JOptionPane.showConfirmDialog(this,
                    "Exported " + (to - from + 1) + " frames to\n" + target.getAbsolutePath() + "\n\nSet it as the background now?",
                    "Done", JOptionPane.YES_NO_OPTION, JOptionPane.INFORMATION_MESSAGE);
            if (answer == JOptionPane.YES_OPTION) {
                applyBackground(target.getAbsolutePath(), doc.delays[Math.min(from, doc.count - 1)]);
            }
        });
    }

    private void exportGif() {
        if (doc == null || stage != Stage.IDLE) {
            return;
        }
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Save GIF");
        chooser.setSelectedFile(new File(doc.file.getParentFile(), baseName(doc.file) + "_slice.gif"));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File target = chooser.getSelectedFile();
        int from = startSlider.getValue();
        int to = endSlider.getValue();
        runExport("Exporting GIF…", () -> doc.exportGif(from, to, target), () -> {
            int answer = JOptionPane.showConfirmDialog(this,
                    "Exported to\n" + target.getAbsolutePath() + "\n\nSet it as the background now?",
                    "Done", JOptionPane.YES_NO_OPTION, JOptionPane.INFORMATION_MESSAGE);
            if (answer == JOptionPane.YES_OPTION) {
                applyBackground(target.getAbsolutePath(), 0);
            }
        });
    }

    private void applyBackground(String path, int frameDelay) {
        DynBgSettings.S s = DynBgSettings.get().s();
        s.path = path;
        s.enabled = true;
        if (frameDelay > 0) {
            s.fps = Math.max(1, Math.min(30, Math.round(1000f / frameDelay)));
        }
        DynBgSettings.get().clamp();
        DynBgService.getInstance().reload();
    }

    private interface IoAction {
        void run() throws Exception;
    }

    private void runExport(String message, IoAction action, Runnable done) {
        stage = Stage.EXPORTING;
        updateEnabled();
        progress.setString(message);
        progress.setStringPainted(true);
        progress.setIndeterminate(true);
        progress.setVisible(true);
        new Thread(() -> {
            try {
                action.run();
                SwingUtilities.invokeLater(() -> {
                    stage = Stage.IDLE;
                    progress.setVisible(false);
                    updateEnabled();
                    done.run();
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(() -> {
                    stage = Stage.IDLE;
                    progress.setVisible(false);
                    updateEnabled();
                    JOptionPane.showMessageDialog(this, "Export failed: " + ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
                });
            }
        }, "DynBG-gif-export").start();
    }

    private void updateEnabled() {
        boolean ready = doc != null && stage == Stage.IDLE;
        framesButton.setEnabled(ready);
        gifButton.setEnabled(ready);
        playButton.setEnabled(ready);
        startSlider.setEnabled(ready);
        endSlider.setEnabled(ready);
        playButton.setText(timer.isRunning() ? "Pause" : "Play");
    }

    private static String baseName(File f) {
        String n = f.getName();
        int dot = n.lastIndexOf('.');
        return dot > 0 ? n.substring(0, dot) : n;
    }

    @Override
    public void dispose() {
        timer.stop();
        if (doc != null) {
            doc.close();
            doc = null;
        }
        super.dispose();
    }

    private static final class PreviewPanel extends JPanel {

        private BufferedImage image;

        PreviewPanel() {
            setBackground(new Color(0x1E1F22));
            setOpaque(true);
        }

        void setImage(BufferedImage img) {
            image = img;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (image == null) {
                return;
            }
            int pw = getWidth();
            int ph = getHeight();
            float scale = Math.min((float) pw / image.getWidth(), (float) ph / image.getHeight());
            int w = Math.max(1, Math.round(image.getWidth() * scale));
            int h = Math.max(1, Math.round(image.getHeight() * scale));
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g2.drawImage(image, (pw - w) / 2, (ph - h) / 2, w, h, null);
            } finally {
                g2.dispose();
            }
        }
    }
}
