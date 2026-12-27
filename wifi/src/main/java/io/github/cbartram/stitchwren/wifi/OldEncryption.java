// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi;

import java.security.GeneralSecurityException;
import java.security.Security;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import javax.net.ssl.SSLContext;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Lets the connections to a machine use TLS with a static RSA key exchange, which Java 25 switches off for the whole
 * program. Only the security property can switch it on again, and that counts for the whole program too. So that no
 * other connection offers it, the suites that connections offer by default are named first. A connection to a machine
 * names its suites itself.
 *
 * <p>Java reads all of this once, when it first sets up TLS. So this has to come before that.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class OldEncryption {
    static final List<String> MACHINE_SUITES = List.of(
            "TLS_RSA_WITH_AES_256_GCM_SHA384",
            "TLS_RSA_WITH_AES_128_GCM_SHA256",
            "TLS_ECDHE_RSA_WITH_AES_256_GCM_SHA384",
            "TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256");

    /** What Java 25 offers by default. A test compares the two. */
    static final String USUAL_SUITES = String.join(",",
            "TLS_AES_256_GCM_SHA384",
            "TLS_AES_128_GCM_SHA256",
            "TLS_CHACHA20_POLY1305_SHA256",
            "TLS_ECDHE_ECDSA_WITH_AES_256_GCM_SHA384",
            "TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256",
            "TLS_ECDHE_ECDSA_WITH_CHACHA20_POLY1305_SHA256",
            "TLS_ECDHE_RSA_WITH_AES_256_GCM_SHA384",
            "TLS_ECDHE_RSA_WITH_CHACHA20_POLY1305_SHA256",
            "TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256",
            "TLS_DHE_RSA_WITH_AES_256_GCM_SHA384",
            "TLS_DHE_RSA_WITH_CHACHA20_POLY1305_SHA256",
            "TLS_DHE_DSS_WITH_AES_256_GCM_SHA384",
            "TLS_DHE_RSA_WITH_AES_128_GCM_SHA256",
            "TLS_DHE_DSS_WITH_AES_128_GCM_SHA256",
            "TLS_ECDHE_ECDSA_WITH_AES_256_CBC_SHA384",
            "TLS_ECDHE_RSA_WITH_AES_256_CBC_SHA384",
            "TLS_ECDHE_ECDSA_WITH_AES_128_CBC_SHA256",
            "TLS_ECDHE_RSA_WITH_AES_128_CBC_SHA256",
            "TLS_DHE_RSA_WITH_AES_256_CBC_SHA256",
            "TLS_DHE_DSS_WITH_AES_256_CBC_SHA256",
            "TLS_DHE_RSA_WITH_AES_128_CBC_SHA256",
            "TLS_DHE_DSS_WITH_AES_128_CBC_SHA256",
            "TLS_ECDHE_ECDSA_WITH_AES_256_CBC_SHA",
            "TLS_ECDHE_RSA_WITH_AES_256_CBC_SHA",
            "TLS_ECDHE_ECDSA_WITH_AES_128_CBC_SHA",
            "TLS_ECDHE_RSA_WITH_AES_128_CBC_SHA",
            "TLS_DHE_RSA_WITH_AES_256_CBC_SHA",
            "TLS_DHE_DSS_WITH_AES_256_CBC_SHA",
            "TLS_DHE_RSA_WITH_AES_128_CBC_SHA",
            "TLS_DHE_DSS_WITH_AES_128_CBC_SHA",
            "TLS_EMPTY_RENEGOTIATION_INFO_SCSV");

    private static Boolean allowed;

    /** Whether the machine's encryption can be used. The first call changes the settings, later ones only answer. */
    static synchronized boolean allow() {
        if (allowed == null) {
            keepOthersAsTheyAre("jdk.tls.client.cipherSuites");
            keepOthersAsTheyAre("jdk.tls.server.cipherSuites");
            String disabled = Security.getProperty("jdk.tls.disabledAlgorithms");
            if (disabled != null) {
                Security.setProperty("jdk.tls.disabledAlgorithms", Arrays.stream(disabled.split(","))
                        .filter(entry -> !entry.strip().startsWith("TLS_RSA_"))
                        .collect(Collectors.joining(",")));
            }
            allowed = isSupported();
        }
        return allowed;
    }

    private static void keepOthersAsTheyAre(String property) {
        if (System.getProperty(property) == null) {
            System.setProperty(property, USUAL_SUITES);
        }
    }

    private static boolean isSupported() {
        try {
            SSLContext context = SSLContext.getInstance("TLSv1.2");
            context.init(null, null, null);
            return Arrays.asList(context.getSupportedSSLParameters().getCipherSuites())
                    .contains(MACHINE_SUITES.getFirst());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Java without TLS 1.2", e);
        }
    }
}
