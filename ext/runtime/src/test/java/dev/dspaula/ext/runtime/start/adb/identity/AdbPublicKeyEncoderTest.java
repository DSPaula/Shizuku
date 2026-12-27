package dev.dspaula.ext.runtime.start.adb.identity;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertTrue;

import java.util.Base64;

import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.RSAKeyGenParameterSpec;

import org.junit.Test;

public class AdbPublicKeyEncoderTest {

    @Test
    public void encodesAndroidAdbPublicKeyStructure() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(new RSAKeyGenParameterSpec(
                2048,
                RSAKeyGenParameterSpec.F4));
        RSAPublicKey publicKey = (RSAPublicKey) generator.generateKeyPair().getPublic();

        byte[] encoded = AdbPublicKeyEncoder.encode(publicKey, "device@test");
        String value = new String(encoded, StandardCharsets.UTF_8);
        int separator = value.indexOf(' ');

        assertTrue(separator > 0);
        assertTrue(value.endsWith("device@test\0"));

        byte[] raw = Base64.getDecoder().decode(value.substring(0, separator));
        assertEquals(AdbPublicKeyEncoder.ENCODED_KEY_SIZE, raw.length);

        ByteBuffer buffer = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(64, buffer.getInt());

        long n0inv = Integer.toUnsignedLong(buffer.getInt());
        BigInteger modulus = readLittleEndianInteger(buffer);
        BigInteger rr = readLittleEndianInteger(buffer);
        long exponent = Integer.toUnsignedLong(buffer.getInt());

        BigInteger radix = BigInteger.ONE.shiftLeft(32);
        assertEquals(publicKey.getModulus(), modulus);
        assertEquals(BigInteger.ONE.shiftLeft(4096).mod(modulus), rr);
        assertEquals(65537L, exponent);
        assertEquals(
                BigInteger.ONE.negate().mod(radix),
                BigInteger.valueOf(n0inv)
                        .multiply(modulus.mod(radix))
                        .mod(radix));
    }

    @Test
    public void rejectsNon2048BitKeys() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(1024);
        RSAPublicKey publicKey = (RSAPublicKey) generator.generateKeyPair().getPublic();

        org.junit.Assert.assertThrows(
                IllegalArgumentException.class,
                () -> AdbPublicKeyEncoder.encode(publicKey, "device"));
    }

    @Test
    public void rejectsInvalidComment() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        RSAPublicKey publicKey = (RSAPublicKey) generator.generateKeyPair().getPublic();

        org.junit.Assert.assertThrows(
                IllegalArgumentException.class,
                () -> AdbPublicKeyEncoder.encode(publicKey, "bad\ncomment"));
    }


    @Test
    public void base64EncoderMatchesRfc4648Vectors() {
        assertArrayEquals("".getBytes(StandardCharsets.US_ASCII),
                AdbBase64.encode(new byte[0]));
        assertArrayEquals("Zg==".getBytes(StandardCharsets.US_ASCII),
                AdbBase64.encode("f".getBytes(StandardCharsets.US_ASCII)));
        assertArrayEquals("Zm8=".getBytes(StandardCharsets.US_ASCII),
                AdbBase64.encode("fo".getBytes(StandardCharsets.US_ASCII)));
        assertArrayEquals("Zm9v".getBytes(StandardCharsets.US_ASCII),
                AdbBase64.encode("foo".getBytes(StandardCharsets.US_ASCII)));
        assertArrayEquals("Zm9vYg==".getBytes(StandardCharsets.US_ASCII),
                AdbBase64.encode("foob".getBytes(StandardCharsets.US_ASCII)));
        assertArrayEquals("Zm9vYmE=".getBytes(StandardCharsets.US_ASCII),
                AdbBase64.encode("fooba".getBytes(StandardCharsets.US_ASCII)));
        assertArrayEquals("Zm9vYmFy".getBytes(StandardCharsets.US_ASCII),
                AdbBase64.encode("foobar".getBytes(StandardCharsets.US_ASCII)));
    }

    private static BigInteger readLittleEndianInteger(ByteBuffer buffer) {
        BigInteger value = BigInteger.ZERO;
        for (int i = 0; i < AdbPublicKeyEncoder.MODULUS_SIZE_WORDS; i++) {
            long word = Integer.toUnsignedLong(buffer.getInt());
            value = value.add(BigInteger.valueOf(word).shiftLeft(i * 32));
        }
        return value;
    }

}
