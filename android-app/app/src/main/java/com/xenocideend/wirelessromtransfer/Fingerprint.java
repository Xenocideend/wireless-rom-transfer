package com.xenocideend.wirelessromtransfer;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** SHA-256 fingerprints of certificates, as lowercase hex, plus the short form shown to people. */
public final class Fingerprint {
    private Fingerprint() {}

    public static String sha256Hex(byte[] data) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(data);
            StringBuilder out = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                out.append(String.format("%02x", b & 0xff));
            }
            return out.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The first 16 hex digits in groups of four, the same as the PC's Handheld app tab shows. */
    public static String shortForm(String hex) {
        if (hex == null || hex.length() < 16) {
            return "";
        }
        return hex.substring(0, 4) + " " + hex.substring(4, 8) + " " + hex.substring(8, 12) + " " + hex.substring(12, 16);
    }
}
