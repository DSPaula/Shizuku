package dev.dspaula.ext.features.network;

import android.content.Context;
import android.content.ContextWrapper;
import android.os.CancellationSignal;
import android.os.OperationCanceledException;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.List;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class AndroidNsdMdnsDiscoveryTest {

    @Test
    public void endpointsUseHostAndPortForEquality() {
        AdbMdnsDiscovery.Endpoint first =
                new AdbMdnsDiscovery.Endpoint("192.168.1.10", 37123);
        AdbMdnsDiscovery.Endpoint same =
                new AdbMdnsDiscovery.Endpoint("192.168.1.10", 37123);
        AdbMdnsDiscovery.Endpoint differentPort =
                new AdbMdnsDiscovery.Endpoint("192.168.1.10", 37124);
        AdbMdnsDiscovery.Endpoint differentHost =
                new AdbMdnsDiscovery.Endpoint("192.168.1.11", 37123);

        org.junit.Assert.assertEquals(first, same);
        org.junit.Assert.assertEquals(first.hashCode(), same.hashCode());
        org.junit.Assert.assertNotEquals(first, differentPort);
        org.junit.Assert.assertNotEquals(first, differentHost);
    }

    @Test
    public void missingNsdReturnsEmptyPairingAndConnectionResults() {
        AndroidNsdMdnsDiscovery discovery =
                new AndroidNsdMdnsDiscovery(new ContextWithoutNsd());

        List<AdbMdnsDiscovery.Endpoint> pairing =
                discovery.discoverPairingEndpoints(new CancellationSignal());
        List<AdbMdnsDiscovery.Endpoint> connection =
                discovery.discoverConnectionEndpoints(new CancellationSignal());

        assertTrue(pairing.isEmpty());
        assertTrue(connection.isEmpty());
    }

    @Test
    public void cancellationIsPropagatedWhenNsdIsMissing() {
        AndroidNsdMdnsDiscovery discovery =
                new AndroidNsdMdnsDiscovery(new ContextWithoutNsd());
        CancellationSignal cancellationSignal = new CancellationSignal();
        cancellationSignal.cancel();

        try {
            discovery.discoverConnectionEndpoints(cancellationSignal);
            fail("Expected OperationCanceledException");
        } catch (OperationCanceledException expected) {
            // Expected: cancellation takes precedence over missing NSD.
        }
    }

    private static final class ContextWithoutNsd extends ContextWrapper {

        ContextWithoutNsd() {
            super(null);
        }

        @Override
        public Context getApplicationContext() {
            return this;
        }

        @Override
        public Object getSystemService(String name) {
            return null;
        }
    }
}
