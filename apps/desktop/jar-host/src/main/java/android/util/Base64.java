package android.util;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Desktop host shim for {@code android.util.Base64} backed by {@link java.util.Base64}.
 */
public final class Base64 {
    public static final int DEFAULT = 0;
    public static final int NO_PADDING = 1;
    public static final int NO_WRAP = 2;
    public static final int CRLF = 4;
    public static final int URL_SAFE = 8;
    public static final int NO_CLOSE = 16;

    private static final int LINE_LENGTH = 76;

    private Base64() {
    }

    public static byte[] decode(String str, int flags) {
        if (str == null) {
            throw new IllegalArgumentException("Input string must not be null");
        }
        return decode(str.getBytes(StandardCharsets.US_ASCII), flags);
    }

    public static byte[] decode(byte[] input, int flags) {
        return decode(input, 0, input.length, flags);
    }

    public static byte[] decode(byte[] input, int offset, int len, int flags) {
        byte[] slice = (offset == 0 && len == input.length)
                ? input
                : Arrays.copyOfRange(input, offset, offset + len);
        String cleaned = new String(slice, StandardCharsets.US_ASCII).replaceAll("\\s+", "");
        java.util.Base64.Decoder decoder = (flags & URL_SAFE) != 0
                ? java.util.Base64.getUrlDecoder()
                : java.util.Base64.getDecoder();
        return decoder.decode(cleaned);
    }

    public static byte[] encode(byte[] input, int flags) {
        return encode(input, 0, input.length, flags);
    }

    public static byte[] encode(byte[] input, int offset, int len, int flags) {
        byte[] slice = (offset == 0 && len == input.length)
                ? input
                : Arrays.copyOfRange(input, offset, offset + len);
        java.util.Base64.Encoder encoder;
        if ((flags & URL_SAFE) != 0) {
            encoder = java.util.Base64.getUrlEncoder();
        } else if ((flags & NO_WRAP) != 0) {
            encoder = java.util.Base64.getEncoder();
        } else {
            byte[] lineSep = (flags & CRLF) != 0
                    ? new byte[]{'\r', '\n'}
                    : new byte[]{'\n'};
            encoder = java.util.Base64.getMimeEncoder(LINE_LENGTH, lineSep);
        }
        if ((flags & NO_PADDING) != 0) {
            encoder = encoder.withoutPadding();
        }
        byte[] encoded = encoder.encode(slice);
        if ((flags & NO_WRAP) == 0 && (flags & URL_SAFE) == 0) {
            // Android's Base64 appends a trailing line break when NO_WRAP is not set.
            byte[] sep = (flags & CRLF) != 0 ? new byte[]{'\r', '\n'} : new byte[]{'\n'};
            byte[] withTrailing = Arrays.copyOf(encoded, encoded.length + sep.length);
            System.arraycopy(sep, 0, withTrailing, encoded.length, sep.length);
            return withTrailing;
        }
        return encoded;
    }

    public static String encodeToString(byte[] input, int flags) {
        return new String(encode(input, flags), StandardCharsets.US_ASCII);
    }

    public static String encodeToString(byte[] input, int offset, int len, int flags) {
        return new String(encode(input, offset, len, flags), StandardCharsets.US_ASCII);
    }
}
