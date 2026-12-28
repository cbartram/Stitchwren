// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.HexFormat;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedTrustManager;

/**
 * One connection to a machine, for one request. Its time is limited as a whole, so that a device that sends a byte now
 * and then ends too. Nothing here connects or sends a second time.
 *
 * <p>Any certificate passes the handshake, since that of a machine is signed by itself and may be expired. The caller
 * compares {@link #fingerprint} before it sends a request.
 */
final class Connection implements AutoCloseable {
    static final int MOST_RECORDED = 2000;
    /** As much as one record of TLS holds, so that the progress doesn't make more records of a design. */
    static final int PIECE = 16 * 1024;

    private final ByteArrayOutputStream received = new ByteArrayOutputStream();
    private final Socket plain;
    private final CountDownLatch done = new CountDownLatch(1);
    private volatile boolean expired;
    private SSLSocket encrypted;
    private String fingerprint;
    private String subject;
    private String cipherSuite;

    private Connection(Socket plain) {
        this.plain = plain;
    }

    /**
     * @param whole      for all that is said on the connection, from the handshake on
     * @param fromTheStart whether {@code whole} already runs while the connection is made
     */
    static Connection open(InetAddress address, int port, Duration connect, Duration whole, boolean fromTheStart)
            throws IOException {
        // A plain socket would follow the system properties for a proxy.
        Connection connection = new Connection(new Socket(Proxy.NO_PROXY));
        try {
            if (fromTheStart) {
                connection.watch(whole);
            }
            connection.plain.connect(new InetSocketAddress(address, port), Math.toIntExact(connect.toMillis()));
            if (!fromTheStart) {
                connection.watch(whole);
            }
            connection.handshake(address, port);
            return connection;
        } catch (IOException e) {
            connection.close();
            throw connection.reason(e);
        }
    }

    private void watch(Duration whole) {
        Thread.ofVirtual().start(() -> {
            try {
                if (!done.await(whole.toMillis(), TimeUnit.MILLISECONDS)) {
                    expired = true;
                    plain.close();
                }
            } catch (InterruptedException | IOException e) {
                Thread.currentThread().interrupt();
            }
        });
    }

    private void handshake(InetAddress address, int port) throws IOException {
        try {
            SSLContext context = SSLContext.getInstance("TLSv1.2");
            context.init(null, new TrustManager[] {new AnyCertificate()}, null);
            encrypted = (SSLSocket) context.getSocketFactory()
                    .createSocket(plain, address.getHostAddress(), port, true);
            encrypted.setEnabledProtocols(new String[] {"TLSv1.2"});
            encrypted.setEnabledCipherSuites(OldEncryption.MACHINE_SUITES.toArray(String[]::new));
            encrypted.startHandshake();
            X509Certificate certificate = (X509Certificate) encrypted.getSession().getPeerCertificates()[0];
            fingerprint = HexFormat.of()
                    .formatHex(MessageDigest.getInstance("SHA-256").digest(certificate.getEncoded()));
            subject = Printable.of(certificate.getSubjectX500Principal().getName(), 200);
            cipherSuite = encrypted.getSession().getCipherSuite();
        } catch (GeneralSecurityException e) {
            throw new IOException("Java can't set up the encryption: " + e.getMessage(), e);
        }
    }

    String fingerprint() {
        return fingerprint;
    }

    String subject() {
        return subject;
    }

    String cipherSuite() {
        return cipherSuite;
    }

    /** @param sentWhole false when the machine said no before it had the whole request */
    record Exchange(HttpAnswer answer, boolean sentWhole) {
    }

    /** @param progress hears how much of the body is written, and must not throw */
    Exchange exchange(MachineRequests.Request request, SendProgress progress) throws IOException {
        try {
            Exchange exchange = converse(request, encrypted.getOutputStream(),
                    new Recording(encrypted.getInputStream()), progress);
            if (expired) {
                throw new SocketTimeoutException();
            }
            return exchange;
        } catch (IOException e) {
            throw reason(e);
        }
    }

    /**
     * Sends the request and reads the answer. When the request can't be sent whole, only a refusal counts as an answer,
     * since a machine may say no before it has read everything. It says nothing about what the machine kept.
     */
    static Exchange converse(MachineRequests.Request request, OutputStream out, InputStream in,
                             SendProgress progress) throws IOException {
        IOException unsent = null;
        try {
            write(request, out, progress);
            progress.waiting();
        } catch (IOException e) {
            unsent = e;
        }
        HttpAnswer answer;
        try {
            answer = HttpAnswer.read(new BufferedInputStream(in));
        } catch (IOException e) {
            throw unsent != null ? unsent : e;
        }
        if (unsent != null && (answer.status() < 400 || answer.status() >= 500)) {
            throw unsent;
        }
        return new Exchange(answer, unsent == null);
    }

    private static void write(MachineRequests.Request request, OutputStream out, SendProgress progress)
            throws IOException {
        byte[] body = request.body();
        progress.sending(0, body.length);
        out.write(request.head().getBytes(StandardCharsets.US_ASCII));
        for (int sent = 0; sent < body.length;) {
            int piece = Math.min(PIECE, body.length - sent);
            out.write(body, sent, piece);
            sent += piece;
            progress.sending(sent, body.length);
        }
        out.flush();
    }

    /** The first bytes that came back, for an answer that can't be read. */
    String received() {
        return received.toString(StandardCharsets.UTF_8);
    }

    /** Keeps the start of what passes through. */
    private final class Recording extends FilterInputStream {
        private Recording(InputStream in) {
            super(in);
        }

        @Override
        public int read() throws IOException {
            int b = super.read();
            if (b >= 0 && received.size() < MOST_RECORDED) {
                received.write(b);
            }
            return b;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            int read = super.read(buffer, offset, length);
            if (read > 0) {
                received.write(buffer, offset, Math.min(read, MOST_RECORDED - received.size()));
            }
            return read;
        }
    }

    private IOException reason(IOException e) {
        return expired ? new SocketTimeoutException("it didn't answer in time") : e;
    }

    @Override
    public void close() {
        try (plain) {
            if (encrypted != null && !encrypted.isClosed()) {
                encrypted.shutdownOutput();
            }
        } catch (IOException e) {
            // The connection is over either way.
        } finally {
            done.countDown();
        }
    }

    /** The extended kind, since Java adds checks of its own to a plain trust manager. */
    private static final class AnyCertificate extends X509ExtendedTrustManager {
        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType, Socket socket) {
            // The fingerprint is compared before anything is sent.
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType, SSLEngine engine) {
            // The fingerprint is compared before anything is sent.
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType) {
            // The fingerprint is compared before anything is sent.
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType, Socket socket) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType, SSLEngine engine) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType) {
            throw new UnsupportedOperationException();
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            return new X509Certificate[0];
        }
    }
}
