package dev.dynamicbackground;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import org.jetbrains.annotations.NotNull;

public final class TrimGifAction extends AnAction {

    @Override
    public void actionPerformed(@NotNull AnActionEvent e) {
        GifTrimDialog.open(null);
    }

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.BGT;
    }
}
