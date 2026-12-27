// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Principal;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.HexFormat;
import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.X509ExtendedKeyManager;

/**
 * A certificate as bad as that of a real device can be: X.509 version 1, 1024 bit, signed by itself with SHA-1,
 * expired, and for a name that no address matches. It is made anew for each test.
 */
public record TestCertificate(KeyPair keys, X509Certificate certificate) {
    private static final byte[] SHA1_WITH_RSA =
            sequence(tagged(0x06, HexFormat.of().parseHex("2a864886f70d010105")), tagged(0x05, new byte[0]));

    public static TestCertificate create() {
        return make(name("56;2;1;1.73.local"), name("56;2;1;1.73.local"));
    }

    /** Java refuses to read this one. */
    public static TestCertificate withoutIssuer() {
        return make(sequence(), name("56;2;1;1.73.local"));
    }

    /** Java refuses to read this one too. */
    public static TestCertificate withoutSubject() {
        return make(name("56;2;1;1.73.local"), sequence());
    }

    private static TestCertificate make(byte[] issuer, byte[] subject) {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(1024);
            KeyPair keys = generator.generateKeyPair();
            byte[] validity = sequence(time("100101000000Z"), time("110101000000Z"));
            byte[] content = sequence(tagged(0x02, BigInteger.ONE.toByteArray()), SHA1_WITH_RSA, issuer, validity,
                    subject, keys.getPublic().getEncoded());
            Signature signature = Signature.getInstance("SHA1withRSA");
            signature.initSign(keys.getPrivate());
            signature.update(content);
            byte[] signed = signature.sign();
            byte[] bits = new byte[signed.length + 1];
            System.arraycopy(signed, 0, bits, 1, signed.length);
            byte[] encoded = sequence(content, SHA1_WITH_RSA, tagged(0x03, bits));
            CertificateFactory factory = CertificateFactory.getInstance("X.509");
            X509Certificate certificate;
            try {
                certificate = (X509Certificate) factory.generateCertificate(new ByteArrayInputStream(encoded));
            } catch (CertificateException e) {
                certificate = new UnreadableCertificate(encoded, keys.getPublic());
            }
            return new TestCertificate(keys, certificate);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    public String fingerprint() {
        try {
            return HexFormat.of()
                    .formatHex(MessageDigest.getInstance("SHA-256").digest(certificate.getEncoded()));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    SSLContext serverContext() {
        try {
            SSLContext context = SSLContext.getInstance("TLSv1.2");
            context.init(new KeyManager[] {new OneKey()}, null, null);
            return context;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Hands out the certificate as it is, also one that no key store takes. */
    private final class OneKey extends X509ExtendedKeyManager {
        @Override
        public String chooseServerAlias(String keyType, Principal[] issuers, Socket socket) {
            return keyType.equals("RSA") ? "machine" : null;
        }

        @Override
        public String chooseEngineServerAlias(String keyType, Principal[] issuers, SSLEngine engine) {
            return chooseServerAlias(keyType, issuers, null);
        }

        @Override
        public X509Certificate[] getCertificateChain(String alias) {
            return new X509Certificate[] {certificate};
        }

        @Override
        public PrivateKey getPrivateKey(String alias) {
            return keys.getPrivate();
        }

        @Override
        public String[] getServerAliases(String keyType, Principal[] issuers) {
            return new String[] {"machine"};
        }

        @Override
        public String[] getClientAliases(String keyType, Principal[] issuers) {
            return new String[0];
        }

        @Override
        public String chooseClientAlias(String[] keyType, Principal[] issuers, Socket socket) {
            return null;
        }
    }

    private static byte[] name(String commonName) {
        return sequence(tagged(0x31, sequence(tagged(0x06, new byte[] {0x55, 0x04, 0x03}),
                tagged(0x0c, commonName.getBytes(StandardCharsets.UTF_8)))));
    }

    private static byte[] time(String text) {
        return tagged(0x17, text.getBytes(StandardCharsets.US_ASCII));
    }

    private static byte[] sequence(byte[]... parts) {
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            all.writeBytes(part);
        }
        return tagged(0x30, all.toByteArray());
    }

    private static byte[] tagged(int tag, byte[] content) {
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        all.write(tag);
        if (content.length < 0x80) {
            all.write(content.length);
        } else if (content.length < 0x100) {
            all.write(0x81);
            all.write(content.length);
        } else {
            all.write(0x82);
            all.write(content.length >> 8);
            all.write(content.length & 0xff);
        }
        all.writeBytes(content);
        return all.toByteArray();
    }
}
