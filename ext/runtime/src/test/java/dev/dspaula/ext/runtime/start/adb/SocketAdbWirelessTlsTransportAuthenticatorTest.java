package dev.dspaula.ext.runtime.start.adb;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class SocketAdbWirelessTlsTransportAuthenticatorTest {

    @Test
    public void recognizesSpecificCertificateAlerts() {
        assertTrue(SocketAdbWirelessTlsTransportAuthenticator
                .isCertificateUnknown(
                        new Exception("Received fatal alert: certificate_unknown")));
        assertFalse(SocketAdbWirelessTlsTransportAuthenticator
                .isCertificateUnknown(
                        new Exception("Received fatal alert: unknown_ca")));
        assertFalse(SocketAdbWirelessTlsTransportAuthenticator
                .isCertificateUnknown(
                        new Exception("Received fatal alert: bad_certificate")));
        assertFalse(SocketAdbWirelessTlsTransportAuthenticator
                .isCertificateUnknown(
                        new Exception("certificate_revoked")));
    }

    @Test
    public void rejectsGenericTlsAlertsAsPairingEvidence() {
        assertFalse(SocketAdbWirelessTlsTransportAuthenticator
                .isCertificateUnknown(
                        new Exception("Received fatal alert: handshake_failure")));
        assertFalse(SocketAdbWirelessTlsTransportAuthenticator
                .isCertificateUnknown(
                        new Exception("SSLV3_ALERT_HANDSHAKE_FAILURE")));
        assertFalse(SocketAdbWirelessTlsTransportAuthenticator
                .isCertificateUnknown(
                        new Exception("Received fatal alert: internal_error")));
        assertFalse(SocketAdbWirelessTlsTransportAuthenticator
                .isCertificateUnknown(
                        new Exception("Connection reset during TLS handshake")));
    }

    @Test
    public void recognizesCertificateAlertInCauseChain() {
        Exception cause = new Exception("unknown_ca");
        Exception outer = new Exception("TLS handshake failed", cause);

        assertFalse(SocketAdbWirelessTlsTransportAuthenticator
                .isCertificateUnknown(outer));
    }
}
