package dev.dynamicbackground;

import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory;
import com.intellij.openapi.options.SearchableConfigurable;
import com.intellij.openapi.ui.TextBrowseFolderListener;
import com.intellij.openapi.ui.TextFieldWithBrowseButton;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.FormBuilder;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.*;
import java.awt.BorderLayout;

public final class DynBgConfigurable implements SearchableConfigurable {

    private JPanel root;
    private JBCheckBox enabled;
    private JBCheckBox wholeWindow;
    private JBCheckBox debugColors;
    private TextFieldWithBrowseButton path;
    private JSlider opacity;
    private JSpinner fps;
    private JBCheckBox idlePause;
    private JSpinner idleDelay;
    private JBCheckBox cpuGuard;

    @Override
    public @NotNull String getId() {
        return "dev.dynamicbackground.settings";
    }

    @Override
    public @Nls String getDisplayName() {
        return "DynBG";
    }

    @Override
    public @Nullable JComponent createComponent() {
        enabled = new JBCheckBox("Enable animated background");
        wholeWindow = new JBCheckBox("Apply to the whole IDE window (experimental)");
        debugColors = new JBCheckBox("Log unresolved fill colors (diagnostics)");
        path = new TextFieldWithBrowseButton();
        path.addBrowseFolderListener(new TextBrowseFolderListener(
                FileChooserDescriptorFactory.createSingleFileOrFolderDescriptor()
                        .withTitle("Select a GIF or a frame folder")));
        JButton trim = new JButton("Trim GIF…");
        trim.addActionListener(e -> {
            GifTrimDialog.open(root);
            path.setText(DynBgSettings.get().s().path);
        });
        JPanel pathRow = new JPanel(new BorderLayout(6, 0));
        pathRow.add(path, BorderLayout.CENTER);
        pathRow.add(trim, BorderLayout.EAST);

        opacity = new JSlider(2, 100, 32);
        opacity.setMajorTickSpacing(20);
        opacity.setPaintTicks(true);

        fps = new JSpinner(new SpinnerNumberModel(12, 1, 30, 1));
        idlePause = new JBCheckBox("Freeze while typing or scrolling");
        idleDelay = new JSpinner(new SpinnerNumberModel(600, 0, 5000, 100));
        cpuGuard = new JBCheckBox("Pause when the machine is busy");

        root = FormBuilder.createFormBuilder()
                .addComponent(enabled)
                .addComponent(wholeWindow)
                .addComponent(debugColors)
                .addLabeledComponent(new JBLabel("GIF or frame folder:"), pathRow)
                .addLabeledComponent(new JBLabel("Opacity (%):"), opacity)
                .addLabeledComponent(new JBLabel("Frames per second:"), fps)
                .addComponent(idlePause)
                .addLabeledComponent(new JBLabel("Resume after idle (ms):"), idleDelay)
                .addComponent(cpuGuard)
                .addComponentFillVertically(new JPanel(), 0)
                .getPanel();
        return root;
    }

    @Override
    public boolean isModified() {
        DynBgSettings.S s = DynBgSettings.get().s();
        return enabled.isSelected() != s.enabled
                || wholeWindow.isSelected() != s.wholeWindow
                || debugColors.isSelected() != s.debugColors
                || !path.getText().trim().equals(s.path)
                || Math.abs(opacity.getValue() / 100f - s.opacity) > 0.001f
                || ((Integer) fps.getValue()) != s.fps
                || idlePause.isSelected() != s.idlePause
                || ((Integer) idleDelay.getValue()) != s.idleDelayMs
                || cpuGuard.isSelected() != s.cpuGuard;
    }

    @Override
    public void apply() {
        DynBgSettings.S s = DynBgSettings.get().s();
        s.enabled = enabled.isSelected();
        s.wholeWindow = wholeWindow.isSelected();
        s.debugColors = debugColors.isSelected();
        s.path = path.getText().trim();
        s.opacity = opacity.getValue() / 100f;
        s.fps = (Integer) fps.getValue();
        s.idlePause = idlePause.isSelected();
        s.idleDelayMs = (Integer) idleDelay.getValue();
        s.cpuGuard = cpuGuard.isSelected();
        DynBgSettings.get().clamp();
        DynBgService.getInstance().reload();
    }

    @Override
    public void reset() {
        if (root == null) {
            return;
        }
        DynBgSettings.S s = DynBgSettings.get().s();
        enabled.setSelected(s.enabled);
        wholeWindow.setSelected(s.wholeWindow);
        debugColors.setSelected(s.debugColors);
        path.setText(s.path);
        opacity.setValue(Math.round(s.opacity * 100f));
        fps.setValue(s.fps);
        idlePause.setSelected(s.idlePause);
        idleDelay.setValue(s.idleDelayMs);
        cpuGuard.setSelected(s.cpuGuard);
    }

    @Override
    public void disposeUIResources() {
        root = null;
        enabled = null;
        wholeWindow = null;
        debugColors = null;
        path = null;
        opacity = null;
        fps = null;
        idlePause = null;
        idleDelay = null;
        cpuGuard = null;
    }
}
