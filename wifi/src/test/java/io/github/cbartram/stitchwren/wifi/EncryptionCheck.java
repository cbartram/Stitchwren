// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi;

import java.io.IOException;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.GeneralSecurityException;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * The program that {@link OldEncryptionTest} starts. It talks to a fake machine on this computer only.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class EncryptionCheck {
    public static void main(String[] args) throws Exception {
        switch (args[0]) {
            case "others" -> others();
            case "defaults" -> printDefaults();
            case "defaultsAfter" -> {
                MachineClient.prepareEncryption();
                printDefaults();
            }
            case "tooLate" -> tooLate();
            default -> throw new IllegalArgumentException(args[0]);
        }
    }

    private static void printDefaults() throws GeneralSecurityException {
        System.out.println(String.join("\n", SSLContext.getDefault().getDefaultSSLParameters().getCipherSuites()));
    }

    private static void tooLate() throws GeneralSecurityException, IOException {
        SSLContext.getDefault().getSocketFactory();
        MachineClient client = new MachineClient(FakeMachine.memory(), new MachineClient.Network(
                host -> new InetAddress[] {InetAddress.ofLiteral(host)}, InetAddress::isLoopbackAddress, 1));
        Reply<?> reply = client.info(FakeMachine.ADDRESS);
        System.out.println("machine client: " + ((Reply.Failed<?>) reply).failure().getClass().getSimpleName());
    }

    private static void others() throws Exception {
        try (FakeMachine machine = new FakeMachine()) {
            Reply<?> reply = machine.client(FakeMachine.memory()).info(FakeMachine.ADDRESS);
            System.out.println("machine client: " + reply.getClass().getSimpleName());
            String url = "https://" + FakeMachine.ADDRESS + ":" + machine.port() + "/info";

            // Trusts any certificate, so that only the encryption can make the connection fail.
            SSLContext own = SSLContext.getInstance("TLS");
            own.init(null, new TrustManager[] {anyCertificate()}, null);

            report("default context", () -> connect(SSLContext.getDefault(), machine.port()));
            report("own context", () -> connect(own, machine.port()));
            report("http client with default context", () -> get(HttpClient.newHttpClient(), url));
            report("http client with own context", () -> get(HttpClient.newBuilder().sslContext(own).build(), url));
            report("https url connection", () -> {
                HttpsURLConnection connection = (HttpsURLConnection) URI.create(url).toURL().openConnection();
                connection.setSSLSocketFactory(own.getSocketFactory());
                connection.getInputStream().close();
            });
            boolean offered = Arrays.stream(own.getDefaultSSLParameters().getCipherSuites())
                    .anyMatch(suite -> suite.startsWith("TLS_RSA_"));
            System.out.println("offered by default: " + (offered ? "TLS_RSA" : "none"));
        }
    }

    private interface Attempt {
        void run() throws Exception;
    }

    private static void report(String name, Attempt attempt) {
        try {
            attempt.run();
            System.out.println(name + ": connected");
        } catch (Exception e) {
            String why = String.valueOf(e);
            System.out.println(name + ": " + (why.contains("handshake_failure") ? "handshake_failure" : why));
        }
    }

    private static void connect(SSLContext context, int port) throws IOException {
        try (SSLSocket socket = (SSLSocket) context.getSocketFactory().createSocket(FakeMachine.ADDRESS, port)) {
            socket.startHandshake();
        }
    }

    private static void get(HttpClient client, String url) throws IOException, InterruptedException {
        try (client) {
            client.send(HttpRequest.newBuilder(URI.create(url)).build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    private static TrustManager anyCertificate() {
        return new X509TrustManager() {
            @Override
            public void checkClientTrusted(X509Certificate[] chain, String authType) {
                // This program has no clients.
            }

            @Override
            public void checkServerTrusted(X509Certificate[] chain, String authType) {
                // Only the encryption is checked here.
            }

            @Override
            public X509Certificate[] getAcceptedIssuers() {
                return new X509Certificate[0];
            }
        };
    }
}
