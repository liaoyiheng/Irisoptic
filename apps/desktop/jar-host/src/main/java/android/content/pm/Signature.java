package android.content.pm;

import java.nio.charset.StandardCharsets;

/**
 * Desktop host shim for {@code android.content.pm.Signature}.
 */
public class Signature {
    private final byte[] signature;

    public Signature(byte[] signature) {
        this.signature = signature == null ? new byte[0] : signature.clone();
    }

    public Signature(String text) {
        this.signature = text == null ? new byte[0] : text.getBytes(StandardCharsets.UTF_8);
    }

    public byte[] toByteArray() {
        return signature.clone();
    }

    public char[] toChars() {
        return toCharsString().toCharArray();
    }

    public String toCharsString() {
        StringBuilder sb = new StringBuilder(signature.length * 2);
        for (byte b : signature) {
            sb.append(String.format("%02x", b & 0xFF));
        }
        return sb.toString();
    }
}
