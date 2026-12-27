package dev.dspaula.ext.app;

import android.content.Context;
import android.content.Intent;
import android.os.UserManager;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class AutostartBootReceiverTest {

    private Context context;
    private UserManager userManager;
    private int calls;
    private boolean receivedUnlocked;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        userManager = (UserManager) context.getSystemService(Context.USER_SERVICE);
        calls = 0;
        receivedUnlocked = false;
    }

    private AutostartBootReceiver newReceiver() {
        return new AutostartBootReceiver((receivedContext, userUnlocked) -> {
            assertEquals(context, receivedContext);
            calls++;
            receivedUnlocked = userUnlocked;
        });
    }

    @Test
    public void bootCompletedDelegatesWhenUserIsUnlocked() {
        Shadows.shadowOf(userManager).setUserUnlocked(true);

        newReceiver().onReceive(
                context,
                new Intent(Intent.ACTION_BOOT_COMPLETED)
        );

        assertEquals(1, calls);
        assertTrue(receivedUnlocked);
    }

    @Test
    public void bootCompletedDelegatesWhenUserIsLocked() {
        Shadows.shadowOf(userManager).setUserUnlocked(false);

        newReceiver().onReceive(
                context,
                new Intent(Intent.ACTION_BOOT_COMPLETED)
        );

        assertEquals(1, calls);
        assertFalse(receivedUnlocked);
    }

    @Test
    public void unrelatedActionIsIgnored() {
        newReceiver().onReceive(context, new Intent("example.UNRELATED"));

        assertEquals(0, calls);
    }

    @Test
    public void nullIntentIsIgnored() {
        newReceiver().onReceive(context, null);

        assertEquals(0, calls);
    }
}
