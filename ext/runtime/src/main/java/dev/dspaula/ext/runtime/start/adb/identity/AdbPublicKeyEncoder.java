package dev.dspaula.ext.runtime.start.adb.identity;


import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.interfaces.RSAPublicKey;
import java.util.Objects;

/**
 * Encodes a 2048-bit RSA public key using Android's adb_auth format.
 */
public final class AdbPublicKeyEncoder {

    public static final int MODULUS_SIZE_BYTES = 256;
    public static final int MODULUS_SIZE_WORDS = MODULUS_SIZE_BYTES / 4;
    public static final int ENCODED_KEY_SIZE = 524;

    private static final BigInteger TWO_TO_32 = BigInteger.ONE.shiftLeft(32);
    private static final BigInteger TWO_TO_4096 = BigInteger.ONE.shiftLeft(4096);

    private AdbPublicKeyEncoder() {
        throw new AssertionError("No instances");
    }

    public static byte[] encode(RSAPublicKey key, String comment) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(comment, "comment");

        BigInteger modulus = key.getModulus();
        BigInteger exponent = key.getPublicExponent();

        if (modulus.bitLength() != 2048) {
            throw new IllegalArgumentException("ADB requires a 2048-bit RSA modulus");
        }
        if (exponent.signum() <= 0 || exponent.bitLength() > 32) {
            throw new IllegalArgumentException("Invalid RSA public exponent");
        }
        if (comment.indexOf('\0') >= 0 || comment.indexOf('\n') >= 0
                || comment.indexOf('\r') >= 0) {
            throw new IllegalArgumentException("Invalid ADB key comment");
        }

        BigInteger n0inv = modulus.mod(TWO_TO_32).modInverse(TWO_TO_32).negate();
        BigInteger rr = TWO_TO_4096.mod(modulus);

        ByteBuffer buffer = ByteBuffer.allocate(ENCODED_KEY_SIZE)
                .order(ByteOrder.LITTLE_ENDIAN);

        buffer.putInt(MODULUS_SIZE_WORDS);
        buffer.putInt(n0inv.intValue());
        putLittleEndianWords(buffer, modulus);
        putLittleEndianWords(buffer, rr);
        buffer.putInt(exponent.intValue());

        byte[] encoded = AdbBase64.encode(buffer.array());
        byte[] suffix = (" " + comment + "\0").getBytes(StandardCharsets.UTF_8);
        byte[] result = new byte[encoded.length + suffix.length];

        System.arraycopy(encoded, 0, result, 0, encoded.length);
        System.arraycopy(suffix, 0, result, encoded.length, suffix.length);
        return result;
    }

    private static void putLittleEndianWords(ByteBuffer buffer, BigInteger value) {
        BigInteger remaining = value;
        for (int i = 0; i < MODULUS_SIZE_WORDS; i++) {
            BigInteger[] division = remaining.divideAndRemainder(TWO_TO_32);
            buffer.putInt(division[1].intValue());
            remaining = division[0];
        }
        if (remaining.signum() != 0) {
            throw new IllegalArgumentException("RSA integer exceeds ADB key width");
        }
    }
}
