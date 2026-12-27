package dev.dspaula.ext.runtime.start.adb.identity;

/**
 * Minimal RFC 4648 Base64 encoder without Android or external dependencies.
 */
final class AdbBase64 {

    private static final char[] ALPHABET =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
                    .toCharArray();

    private AdbBase64() {
        throw new AssertionError("No instances");
    }

    static byte[] encode(byte[] input) {
        int outputLength = ((input.length + 2) / 3) * 4;
        byte[] output = new byte[outputLength];
        int source = 0;
        int target = 0;

        while (source < input.length) {
            int remaining = input.length - source;
            int value = (input[source++] & 0xff) << 16;

            if (remaining > 1) {
                value |= (input[source++] & 0xff) << 8;
            }
            if (remaining > 2) {
                value |= input[source++] & 0xff;
            }

            output[target++] = (byte) ALPHABET[(value >>> 18) & 0x3f];
            output[target++] = (byte) ALPHABET[(value >>> 12) & 0x3f];
            output[target++] = remaining > 1
                    ? (byte) ALPHABET[(value >>> 6) & 0x3f] : (byte) '=';
            output[target++] = remaining > 2
                    ? (byte) ALPHABET[value & 0x3f] : (byte) '=';
        }

        return output;
    }

    static byte[] decode(byte[] input) {
        if (input.length == 0) {
            return new byte[0];
        }
        if ((input.length & 3) != 0) {
            throw new IllegalArgumentException("Invalid Base64 length");
        }

        int padding = input[input.length - 1] == '=' ? 1 : 0;
        if (input.length > 1 && input[input.length - 2] == '=') {
            padding++;
        }
        byte[] output = new byte[(input.length / 4) * 3 - padding];
        int accumulator = 0;
        int bits = 0;
        int target = 0;

        for (int i = 0; i < input.length; i++) {
            int value = input[i] & 0xff;
            if (value == '=') {
                if (i < input.length - padding) {
                    throw new IllegalArgumentException("Invalid Base64 padding");
                }
                continue;
            }

            int decoded;
            if (value >= 'A' && value <= 'Z') decoded = value - 'A';
            else if (value >= 'a' && value <= 'z') decoded = value - 'a' + 26;
            else if (value >= '0' && value <= '9') decoded = value - '0' + 52;
            else if (value == '+') decoded = 62;
            else if (value == '/') decoded = 63;
            else throw new IllegalArgumentException("Invalid Base64 character");

            if (i >= input.length - padding) {
                throw new IllegalArgumentException("Invalid Base64 padding");
            }

            accumulator = (accumulator << 6) | decoded;
            bits += 6;
            if (bits >= 8) {
                bits -= 8;
                if (target < output.length) {
                    output[target++] = (byte) (accumulator >>> bits);
                }
            }
        }

        if (target != output.length || (padding == 1 && (input[input.length - 2] == '='
                || (decodeValue(input[input.length - 2]) & 0x03) != 0))
                || (padding == 2 && (decodeValue(input[input.length - 3]) & 0x0f) != 0)) {
            throw new IllegalArgumentException("Non-canonical Base64 encoding");
        }
        return output;
    }

    private static int decodeValue(byte value) {
        int c = value & 0xff;
        if (c >= 'A' && c <= 'Z') return c - 'A';
        if (c >= 'a' && c <= 'z') return c - 'a' + 26;
        if (c >= '0' && c <= '9') return c - '0' + 52;
        if (c == '+') return 62;
        if (c == '/') return 63;
        throw new IllegalArgumentException("Invalid Base64 character");
    }
}
