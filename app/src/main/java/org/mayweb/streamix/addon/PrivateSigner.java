package org.mayweb.streamix.addon;

import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.security.SecureRandom;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Pure-Java crypto for the private content API (no Android classes, so it can be unit-tested).
 *
 * secret   = keyBlob XOR SHA-256(certDigest || "streamix.private.v1")
 * signature = hex( HMAC-SHA256(secret, METHOD \n ROUTE \n TIME \n NONCE \n DEVICE) )
 */
public final class PrivateSigner {

    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final String DERIVE_LABEL = "streamix.private.v1";
    private static final SecureRandom RANDOM = new SecureRandom();

    private PrivateSigner() {
    }

    public static byte[] deriveSecret(String blobHex, byte[] certSha256) throws Exception {
        byte[] blob = unhex(blobHex);

        if (blob.length != 32 || certSha256 == null || certSha256.length != 32) {
            throw new Exception("Private key material has the wrong size.");
        }

        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        sha.update(certSha256);
        sha.update(DERIVE_LABEL.getBytes(UTF8));
        byte[] mask = sha.digest();

        byte[] secret = new byte[32];
        for (int i = 0; i < 32; i++) {
            secret[i] = (byte) (blob[i] ^ mask[i]);
        }
        return secret;
    }

    public static String sign(
            byte[] secret,
            String method,
            String route,
            long unixSeconds,
            String nonce,
            String device) throws Exception {

        String canonical = method.toUpperCase(java.util.Locale.US)
                + "\n" + route
                + "\n" + unixSeconds
                + "\n" + nonce
                + "\n" + device;

        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret, "HmacSHA256"));
        return hex(mac.doFinal(canonical.getBytes(UTF8)));
    }

    public static String newNonce() {
        byte[] b = new byte[12];
        RANDOM.nextBytes(b);
        return hex(b);
    }

    public static String hex(byte[] bytes) {
        char[] digits = "0123456789abcdef".toCharArray();
        char[] out = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            out[i * 2] = digits[(bytes[i] >> 4) & 0xF];
            out[i * 2 + 1] = digits[bytes[i] & 0xF];
        }
        return new String(out);
    }

    public static byte[] unhex(String s) throws Exception {
        if (s == null || s.length() % 2 != 0) {
            throw new Exception("Bad hex.");
        }
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) {
            int hi = Character.digit(s.charAt(i * 2), 16);
            int lo = Character.digit(s.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) {
                throw new Exception("Bad hex.");
            }
            out[i] = (byte) ((hi << 4) | lo);
        }
        return out;
    }
}
