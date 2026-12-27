package dev.dspaula.ext.app;

import android.content.Context;

import androidx.work.Configuration;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class ExtAppCompositionTest {

    @Test
    public void exposesConfigurationAndEnforcesInitializationContracts() {
        Context context = RuntimeEnvironment.getApplication();

        ExtAppComposition first = ExtAppComposition.getInstance(context);
        ExtAppComposition second = ExtAppComposition.getInstance(context);

        assertSame(first, second);

        Configuration configuration =
                ExtAppComposition.createWorkManagerConfiguration(context);

        assertNotNull(configuration);
        assertNotNull(configuration.getWorkerFactory());

        assertThrows(
                IllegalStateException.class,
                first::getRuntime
        );

        assertThrows(
                IllegalStateException.class,
                first::getAutostartController
        );

        assertThrows(
                NullPointerException.class,
                () -> first.initialize(null)
        );
    }
}
