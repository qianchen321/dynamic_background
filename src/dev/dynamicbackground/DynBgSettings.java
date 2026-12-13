package dev.dynamicbackground;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

@State(name = "DynBG", storages = @Storage("dynbg.xml"))
public final class DynBgSettings implements PersistentStateComponent<DynBgSettings.S> {

    public static final class S {
        public String path = "";
        public boolean enabled = true;
        public float opacity = 0.32f;
        public int fps = 12;
        public boolean wholeWindow = false;
        public boolean idlePause = false;
        public int idleDelayMs = 600;
        public boolean cpuGuard = false;
        public float cpuCeiling = 0.55f;
        public boolean debugColors = false;
    }

    private S state = new S();

    public static DynBgSettings get() {
        return ApplicationManager.getApplication().getService(DynBgSettings.class);
    }

    public S s() {
        return state;
    }

    @Override
    public @Nullable S getState() {
        return state;
    }

    @Override
    public void loadState(@NotNull S s) {
        state = s;
        clamp();
    }

    public void clamp() {
        if (state.opacity < 0.02f) state.opacity = 0.02f;
        if (state.opacity > 1f) state.opacity = 1f;
        if (state.fps < 1) state.fps = 1;
        if (state.fps > 30) state.fps = 30;
        if (state.idleDelayMs < 0) state.idleDelayMs = 0;
        if (state.cpuCeiling < 0.1f) state.cpuCeiling = 0.1f;
        if (state.cpuCeiling > 1f) state.cpuCeiling = 1f;
    }
}
