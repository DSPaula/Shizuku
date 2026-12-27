package dev.dspaula.ext.features.devhide;

import android.provider.Settings;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import dev.dspaula.ext.core.diagnostics.DiagnosticLog;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class DevhideControllerTest {

    private static final class FakePrefs implements DevhidePreferences {
        Set<String> targets = Collections.emptySet();
        boolean hideDev = true;
        boolean hideAdb = false;
        boolean autoWatch = false;
        boolean hidden = false;
        String hiddenPkg = null;
        int savedDev = -1;
        int savedAdb = -1;

        @NonNull @Override public Set<String> getTargetPackages() { return targets; }
        @Override public void setTargetPackages(@NonNull Set<String> packages) { targets = packages; }
        @Override public boolean isHideDevOptionsEnabled() { return hideDev; }
        @Override public void setHideDevOptionsEnabled(boolean enabled) { hideDev = enabled; }
        @Override public boolean isHideAdbEnabled() { return hideAdb; }
        @Override public void setHideAdbEnabled(boolean enabled) { hideAdb = enabled; }
        @Override public boolean isAutoWatchEnabled() { return autoWatch; }
        @Override public void setAutoWatchEnabled(boolean enabled) { autoWatch = enabled; }
        @Override public boolean isCurrentlyHidden() { return hidden; }
        @Nullable @Override public String getHiddenForPackage() { return hiddenPkg; }
        @Override public int getSavedDevOptionsValue() { return savedDev; }
        @Override public int getSavedAdbValue() { return savedAdb; }

        @Override
        public void saveHiddenSnapshot(@NonNull String packageName, int devVal, int adbVal) {
            hidden = true;
            hiddenPkg = packageName;
            savedDev = devVal;
            savedAdb = adbVal;
        }

        @Override
        public void clearHiddenSnapshot() {
            hidden = false;
            hiddenPkg = null;
            savedDev = -1;
            savedAdb = -1;
        }
    }

    private static final class FakeSettings implements SystemSettingsAccessor {
        boolean permission = true;
        final Map<String, Integer> globals = new HashMap<>();

        @Override public boolean hasWriteSecureSettingsPermission() { return permission; }

        @Override
        public int getGlobalInt(@NonNull String name, int defaultValue) {
            Integer v = globals.get(name);
            return v != null ? v : defaultValue;
        }

        @Override
        public boolean putGlobalInt(@NonNull String name, int value) {
            globals.put(name, value);
            return true;
        }
    }

    @Test
    public void failsCleanlyWithoutWriteSecureSettingsPermission() {
        FakePrefs prefs = new FakePrefs();
        FakeSettings settings = new FakeSettings();
        settings.permission = false;
        DevhideController controller = new DevhideController(prefs, settings, new DiagnosticLog());

        DevhideController.ActionResult res = controller.hideForPackage("com.bank.app");
        assertFalse(res.isSuccess());
        assertEquals("MISSING_PERMISSION", res.getErrorCode());
        assertFalse(prefs.isCurrentlyHidden());
    }

    @Test
    public void hidesOnlySelectedFlagsPreservesSnapshotAndRestoresExactValues() {
        FakePrefs prefs = new FakePrefs();
        prefs.hideDev = true;
        prefs.hideAdb = false;

        FakeSettings settings = new FakeSettings();
        settings.globals.put(Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 1);
        settings.globals.put(Settings.Global.ADB_ENABLED, 1);

        DiagnosticLog log = new DiagnosticLog();
        DevhideController controller = new DevhideController(prefs, settings, log);

        DevhideController.ActionResult firstHide = controller.hideForPackage("com.bank.app");
        assertTrue(firstHide.isSuccess());
        assertTrue(firstHide.isChanged());
        assertEquals(0, settings.getGlobalInt(Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, -1));
        assertEquals(1, settings.getGlobalInt(Settings.Global.ADB_ENABLED, -1));
        assertEquals(1, prefs.getSavedDevOptionsValue());
        assertEquals(-1, prefs.getSavedAdbValue());

        // Calling hide again while already hidden must NOT overwrite snapshot with 0.
        DevhideController.ActionResult secondHide = controller.hideForPackage("com.bank.app");
        assertTrue(secondHide.isSuccess());
        assertFalse(secondHide.isChanged());
        assertEquals(1, prefs.getSavedDevOptionsValue());

        DevhideController.ActionResult restored = controller.restoreIfHidden("user_return");
        assertTrue(restored.isSuccess());
        assertTrue(restored.isChanged());
        assertEquals(1, settings.getGlobalInt(Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, -1));
        assertEquals(1, settings.getGlobalInt(Settings.Global.ADB_ENABLED, -1));
        assertFalse(prefs.isCurrentlyHidden());
        assertTrue(log.formatAll().contains("Restored flags"));
    }

    @Test
    public void hidesAndRestoresBothDevAndAdbWhenOptedIn() {
        FakePrefs prefs = new FakePrefs();
        prefs.hideDev = true;
        prefs.hideAdb = true;

        FakeSettings settings = new FakeSettings();
        settings.globals.put(Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 1);
        settings.globals.put(Settings.Global.ADB_ENABLED, 1);

        DevhideController controller = new DevhideController(prefs, settings, null);
        assertTrue(controller.hideForPackage("com.wallet.app").isChanged());
        assertEquals(0, settings.getGlobalInt(Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, -1));
        assertEquals(0, settings.getGlobalInt(Settings.Global.ADB_ENABLED, -1));

        assertTrue(controller.restoreIfHidden("manual").isChanged());
        assertEquals(1, settings.getGlobalInt(Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, -1));
        assertEquals(1, settings.getGlobalInt(Settings.Global.ADB_ENABLED, -1));
    }
}
