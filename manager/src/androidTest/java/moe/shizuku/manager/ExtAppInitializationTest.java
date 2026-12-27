package moe.shizuku.manager;

import android.content.Context;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.work.Configuration;
import androidx.work.WorkManager;

import dev.dspaula.ext.app.ExtAppComposition;
import dev.dspaula.ext.runtime.ShizukuRuntime;
import dev.dspaula.ext.features.autostart.AutostartController;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public class ExtAppInitializationTest {

    @Test
    public void applicationInitializesSharedRuntimeAndWorkManager() {
        Context context = InstrumentationRegistry
                .getInstrumentation()
                .getTargetContext();

        Context applicationContext = context.getApplicationContext();

        assertTrue(
                "The target application must be ShizukuApplication",
                applicationContext instanceof ShizukuApplication
        );

        ShizukuApplication application =
                (ShizukuApplication) applicationContext;

        ExtAppComposition composition =
                ExtAppComposition.getInstance(application);

        ShizukuRuntime runtime = composition.getRuntime();
        AutostartController controller =
                composition.getAutostartController();

        assertNotNull(runtime);
        assertNotNull(controller);
        assertSame(runtime, composition.getRuntime());
        assertSame(controller, composition.getAutostartController());

        Configuration configuration =
                application.getWorkManagerConfiguration();

        assertNotNull(configuration);
        assertNotNull(configuration.getWorkerFactory());
        assertNotNull(WorkManager.getInstance(application));
    }
}
