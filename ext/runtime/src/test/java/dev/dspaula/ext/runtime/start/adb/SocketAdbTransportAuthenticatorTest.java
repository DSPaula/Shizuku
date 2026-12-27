package dev.dspaula.ext.runtime.start.adb;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.os.CancellationSignal;

import dev.dspaula.ext.features.network.NetworkTransportSelector;
import dev.dspaula.ext.runtime.start.adb.SharedAdbIdentity;
import dev.dspaula.ext.runtime.start.adb.identity.AdbPublicKeyEncoder;
import dev.dspaula.ext.runtime.start.adb.protocol.AdbMessage;
import dev.dspaula.ext.runtime.start.adb.protocol.AdbPacketReader;
import dev.dspaula.ext.runtime.start.adb.protocol.AdbPacketWriter;
import dev.dspaula.ext.runtime.start.adb.protocol.AdbProtocol;

import java.net.ServerSocket;
import java.net.Socket;
import java.lang.reflect.Constructor;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.RSAKeyGenParameterSpec;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class SocketAdbTransportAuthenticatorTest {

    @Test
    public void authenticatesWhenRsaSignatureIsAccepted() throws Exception {
        TestIdentity identity = newIdentity();
        byte[] token = "adb-token-signature-path".getBytes("UTF-8");

        try (ServerSocket server = new ServerSocket(0)) {
            Thread peer = new Thread(() -> {
                try (Socket socket = server.accept()) {
                    AdbPacketReader reader = new AdbPacketReader(socket.getInputStream());
                    AdbPacketWriter writer = new AdbPacketWriter(socket.getOutputStream());

                    AdbMessage hello = reader.read();
                    assertEquals(AdbProtocol.A_CNXN, hello.getCommand());
                    assertEquals(AdbProtocol.A_VERSION, hello.getArg0());

                    writer.write(new AdbMessage(
                            AdbProtocol.A_AUTH,
                            AdbProtocol.ADB_AUTH_TOKEN,
                            0,
                            token));

                    AdbMessage auth = reader.read();
                    assertEquals(AdbProtocol.A_AUTH, auth.getCommand());
                    assertEquals(AdbProtocol.ADB_AUTH_SIGNATURE, auth.getArg0());

                    Signature verifier = Signature.getInstance("SHA1withRSA");
                    verifier.initVerify(identity.getPublicKey());
                    verifier.update(token);
                    assertTrue(verifier.verify(auth.getData()));

                    writer.write(connectionMessage());
                } catch (Exception exception) {
                    throw new AssertionError(exception);
                }
            });
            peer.start();

            AuthenticatedAdbConnection connection = authenticator(identity)
                    .authenticate(candidate(server.getLocalPort()),
                            new CancellationSignal());

            assertNotNull(connection);
            assertEquals(AdbProtocol.A_MAXDATA, connection.getMaxData());
            assertNotNull(connection.getInputStream());
            assertNotNull(connection.getOutputStream());
            connection.close();
            peer.join(5_000);
            assertTrue(!peer.isAlive());
        }
    }

    @Test
    public void sendsPublicKeyAfterSignatureIsNotAccepted() throws Exception {
        TestIdentity identity = newIdentity();
        byte[] token = "adb-token-public-key-path".getBytes("UTF-8");
        byte[] expectedPublicKey = identity.publicKeyForAuthentication();

        try (ServerSocket server = new ServerSocket(0)) {
            Thread peer = new Thread(() -> {
                try (Socket socket = server.accept()) {
                    AdbPacketReader reader = new AdbPacketReader(socket.getInputStream());
                    AdbPacketWriter writer = new AdbPacketWriter(socket.getOutputStream());

                    assertEquals(AdbProtocol.A_CNXN, reader.read().getCommand());
                    writer.write(new AdbMessage(
                            AdbProtocol.A_AUTH,
                            AdbProtocol.ADB_AUTH_TOKEN,
                            0,
                            token));

                    AdbMessage signature = reader.read();
                    assertEquals(AdbProtocol.ADB_AUTH_SIGNATURE, signature.getArg0());

                    writer.write(new AdbMessage(
                            AdbProtocol.A_AUTH,
                            AdbProtocol.ADB_AUTH_TOKEN,
                            0,
                            token));

                    AdbMessage publicKey = reader.read();
                    assertEquals(AdbProtocol.A_AUTH, publicKey.getCommand());
                    assertEquals(AdbProtocol.ADB_AUTH_RSAPUBLICKEY, publicKey.getArg0());
                    assertArrayEquals(expectedPublicKey, publicKey.getData());

                    writer.write(connectionMessage());
                } catch (Exception exception) {
                    throw new AssertionError(exception);
                }
            });
            peer.start();

            AuthenticatedAdbConnection connection = authenticator(identity)
                    .authenticate(candidate(server.getLocalPort()),
                            new CancellationSignal());

            assertNotNull(connection);
            connection.close();
            peer.join(5_000);
            assertTrue(!peer.isAlive());
        }
    }

    private static AdbMessage connectionMessage() {
        return new AdbMessage(
                AdbProtocol.A_CNXN,
                AdbProtocol.A_VERSION,
                AdbProtocol.A_MAXDATA,
                "device::");
    }

    private static SocketAdbTransportAuthenticator authenticator(
            SharedAdbIdentity identity) {
        return new SocketAdbTransportAuthenticator(identity, 2_000, 5_000);
    }

    private static NetworkTransportSelector.Candidate candidate(int port)
            throws Exception {
        Constructor<NetworkTransportSelector.Candidate> constructor =
                NetworkTransportSelector.Candidate.class.getDeclaredConstructor(
                        NetworkTransportSelector.Transport.class,
                        String.class,
                        int.class);
        constructor.setAccessible(true);
        return constructor.newInstance(
                NetworkTransportSelector.Transport.TCP_CLASSIC,
                "127.0.0.1",
                port);
    }

    private static TestIdentity newIdentity() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(new RSAKeyGenParameterSpec(
                2048,
                RSAKeyGenParameterSpec.F4));
        return new TestIdentity(generator.generateKeyPair());
    }

    private static final class TestIdentity implements SharedAdbIdentity {
        private final KeyPair keyPair;

        private TestIdentity(KeyPair keyPair) {
            this.keyPair = keyPair;
        }

        @Override
        public byte[] signToken(byte[] token) throws java.security.GeneralSecurityException {
            Signature signer = Signature.getInstance("SHA1withRSA");
            signer.initSign(keyPair.getPrivate());
            signer.update(token);
            return signer.sign();
        }

        @Override
        public byte[] publicKeyForAuthentication() {
            return AdbPublicKeyEncoder.encode(
                    (RSAPublicKey) keyPair.getPublic(),
                    "runtime-test");
        }

        private RSAPublicKey getPublicKey() {
            return (RSAPublicKey) keyPair.getPublic();
        }
    }
}
