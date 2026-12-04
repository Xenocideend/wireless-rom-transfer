package com.xenocideend.wirelessromtransfer;

import java.security.cert.CertificateEncodingException;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;

import javax.net.ssl.X509TrustManager;

/**
 * Trusts exactly one certificate: the PC's self-signed one, recorded when the handheld was paired.
 * With no pin yet (while pairing) it accepts the certificate and remembers its fingerprint.
 */
public final class PinnedTrust implements X509TrustManager {
    private final String expectedPin;
    private volatile String seenFingerprint = "";

    public PinnedTrust(String expectedPin) {
        this.expectedPin = expectedPin == null ? "" : expectedPin.toLowerCase();
    }

    public String seenFingerprint() {
        return seenFingerprint;
    }

    @Override
    public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
        if (chain == null || chain.length == 0) {
            throw new CertificateException("no certificate");
        }
        String fingerprint;
        try {
            fingerprint = Fingerprint.sha256Hex(chain[0].getEncoded());
        } catch (CertificateEncodingException e) {
            throw new CertificateException(e);
        }
        seenFingerprint = fingerprint;
        if (!expectedPin.isEmpty() && !expectedPin.equals(fingerprint)) {
            throw new CertificateException("This PC's certificate changed. Pair again if you trust it.");
        }
    }

    @Override
    public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
        throw new CertificateException("client certificates are not used");
    }

    @Override
    public X509Certificate[] getAcceptedIssuers() {
        return new X509Certificate[0];
    }
}
