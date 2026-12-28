// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.net.ssl.SSLSocket;

/**
 * A Brother machine on the loopback address of this computer, with the encryption of a real one: TLS 1.2 with only
 * {@code TLS_RSA_WITH_AES_256_GCM_SHA384}. It can be told to behave badly at each step.
 */
public final class FakeMachine implements AutoCloseable {
    public static final String ADDRESS = "127.0.0.1";

    public enum Step {
        INFO, STATUS, UPLOAD
    }

    public enum Behavior {
        NORMAL,
        /** Takes the request and never answers. */
        SILENT,
        /** Answers one byte at a time, far too slowly. */
        TRICKLE,
        /** Takes the request and ends the connection without an answer. A design has arrived by then. */
        DROP,
        /** Ends the connection while the request comes in. */
        DROP_IN_REQUEST,
        /** Announces more than it sends. */
        CUT_OFF,
        HUGE_BODY,
        HUGE_HEADERS,
        /** Sends bytes that are no HTTP. */
        GARBAGE,
        /** Sends another page, with a redirect. */
        REDIRECT,
        /** Answers as another kind of device does. */
        OTHER_DEVICE,
        SERVER_ERROR,
        UNAVAILABLE,
        BAD_REQUEST,
        FORBIDDEN,
        /** Says OK and ends before a body whose length it never gave. */
        OK_WITHOUT_BODY,
        /** Says OK with a body of no bytes. */
        OK_EMPTY,
        OK_WITH_ZERO,
        OK_WITH_ERROR,
        REQUEST_TIMEOUT,
        /** Sends bytes that are no HTTP, among them some that steer a terminal. */
        OTHER_BYTES
    }

    /** How the body of an answer is marked off. */
    public enum Framing {
        LENGTH, CHUNKED, CLOSE
    }

    public record Request(String head, byte[] body) {
    }

    private final ServerSocket server;
    private final Map<Step, Behavior> behaviors = new ConcurrentHashMap<>();
    private final List<Request> requests = new CopyOnWriteArrayList<>();
    private final List<byte[]> designs = new CopyOnWriteArrayList<>();
    private final List<String> files = new CopyOnWriteArrayList<>(List.of("32769.PES"));
    private final List<Socket> sockets = new CopyOnWriteArrayList<>();
    private final AtomicInteger connections = new AtomicInteger();
    private final AtomicInteger uploadsBegun = new AtomicInteger();
    private volatile TestCertificate certificate = TestCertificate.create();
    private volatile Framing framing = Framing.LENGTH;
    private volatile boolean abruptClose;
    private volatile boolean multipartOnly;
    private volatile boolean firstStatusFormGets500;
    private volatile long free = 4_133_845;
    private volatile int errorCode;
    private volatile String info = """
            {"model":56,"type":2,"oem":1,"version":"1.73","machine-id":"fake-id","serial":"FAKE0001",\
            "name":"Fake","apis":{"pedxml":{"version":1}},\
            "features":{"embwidth":1000,"embheight":1000,"postsize":1048576}}""";

    public FakeMachine() {
        if (!OldEncryption.allow()) {
            throw new IllegalStateException("TLS was set up before the fake machine");
        }
        try {
            server = new ServerSocket(0, 20, InetAddress.getByName(ADDRESS));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Thread.ofVirtual().start(this::serve);
    }

    /** A client that reaches this computer only, so that a test can't reach a device by accident. */
    public MachineClient client(CertificateMemory memory) {
        return new MachineClient(memory, new MachineClient.Network(
                host -> new InetAddress[] {InetAddress.ofLiteral(host)}, InetAddress::isLoopbackAddress, port()));
    }

    public static CertificateMemory memory() {
        Map<String, String> kept = new ConcurrentHashMap<>();
        return new CertificateMemory() {
            @Override
            public Optional<String> recall(String machine) {
                return Optional.ofNullable(kept.get(machine));
            }

            @Override
            public void remember(String machine, String fingerprint) {
                kept.put(machine, fingerprint);
            }
        };
    }

    public int port() {
        return server.getLocalPort();
    }

    public void on(Step step, Behavior behavior) {
        behaviors.put(step, behavior);
    }

    public void certificate(TestCertificate other) {
        certificate = other;
    }

    public TestCertificate certificate() {
        return certificate;
    }

    public void framing(Framing other) {
        framing = other;
    }

    /** Ends connections without ending the encryption first. */
    public void abruptClose() {
        abruptClose = true;
    }

    /** Takes both questions as multipart with plain text only, and answers 500 to the other form. */
    public void multipartOnly() {
        multipartOnly = true;
    }

    /** Answers 500 to the first form of the status question, so that the behavior meets the second one. */
    public void firstStatusFormGets500() {
        firstStatusFormGets500 = true;
    }

    public void free(long bytes) {
        free = bytes;
    }

    public void errorCode(int code) {
        errorCode = code;
    }

    /** The JSON that /info answers. */
    public void info(String json) {
        info = json;
    }

    public void files(List<String> names) {
        files.clear();
        files.addAll(names);
    }

    public List<Request> requests() {
        return requests;
    }

    /** The designs that arrived. */
    public List<byte[]> designs() {
        return designs;
    }

    /** How many uploads have begun to arrive, counted at their headers. */
    public int uploadsBegun() {
        return uploadsBegun.get();
    }

    public int connections() {
        return connections.get();
    }

    @Override
    public void close() throws IOException {
        server.close();
        for (Socket socket : sockets) {
            socket.close();
        }
    }

    private void serve() {
        while (!server.isClosed()) {
            try {
                Socket plain = server.accept();
                sockets.add(plain);
                connections.incrementAndGet();
                Thread.ofVirtual().start(() -> answer(plain));
            } catch (IOException e) {
                return;
            }
        }
    }

    private void answer(Socket plain) {
        try (plain) {
            SSLSocket socket = (SSLSocket) certificate.serverContext().getSocketFactory()
                    .createSocket(plain, null, false);
            socket.setUseClientMode(false);
            socket.setEnabledProtocols(new String[] {"TLSv1.2"});
            socket.setEnabledCipherSuites(new String[] {"TLS_RSA_WITH_AES_256_GCM_SHA384"});
            socket.startHandshake();
            exchange(plain, socket);
            if (!abruptClose) {
                socket.shutdownOutput();
            }
        } catch (IOException e) {
            // The client went away, which some tests want.
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void exchange(Socket plain, SSLSocket socket) throws IOException, InterruptedException {
        InputStream in = new BufferedInputStream(socket.getInputStream());
        String head = head(in);
        if (head.isEmpty() || !head.contains("\r\nUser-Agent: Design Database Transfer\r\n")) {
            return;
        }
        Matcher announced = Pattern.compile("Content-Length: (\\d+)").matcher(head);
        int length = announced.find() ? Integer.parseInt(announced.group(1)) : 0;
        Step step = head.startsWith("GET /info ") ? Step.INFO
                : head.contains("\r\nConnection: Keep-Alive\r\n") ? Step.UPLOAD : Step.STATUS;
        if (step == Step.UPLOAD) {
            uploadsBegun.incrementAndGet();
        }
        Behavior behavior = behaviors.getOrDefault(step, Behavior.NORMAL);
        if (behavior == Behavior.DROP_IN_REQUEST) {
            in.readNBytes(length / 2);
            plain.setSoLinger(true, 0);
            plain.close();
            return;
        }
        byte[] body = in.readNBytes(length);
        requests.add(new Request(head, body));
        if (body.length < length) {
            return;
        }
        OutputStream out = socket.getOutputStream();
        if (multipartOnly && step != Step.INFO
                && !new String(body, StandardCharsets.ISO_8859_1).contains("Content-Type:text/plain\r\n")) {
            write(out, "HTTP/1.1 500 Internal Server Error\r\nContent-Length: 0\r\n\r\n");
            return;
        }
        if (firstStatusFormGets500 && step == Step.STATUS && head.contains("x-www-form-urlencoded")) {
            write(out, "HTTP/1.1 500 Internal Server Error\r\nContent-Length: 0\r\n\r\n");
            return;
        }
        if (step == Step.UPLOAD && (behavior == Behavior.NORMAL || behavior == Behavior.DROP)) {
            store(head, body);
        }
        switch (behavior) {
            case NORMAL -> normal(out, step);
            case SILENT -> Thread.sleep(60_000);
            case TRICKLE -> trickle(out);
            case DROP, DROP_IN_REQUEST -> plain.close();
            case CUT_OFF -> write(out, "HTTP/1.1 200 OK\r\nContent-Length: 500\r\n\r\n<respose_info><respose_st");
            case HUGE_BODY -> huge(out, "HTTP/1.1 200 OK\r\n\r\n");
            case HUGE_HEADERS -> huge(out, "HTTP/1.1 200 OK\r\nX: ");
            case GARBAGE, OTHER_BYTES -> write(out, "SSH-2.0-OpenSSH_9.6 \u001b[2J\r\n");
            case REDIRECT -> write(out, "HTTP/1.1 302 Found\r\nLocation: https://127.0.0.1:" + port()
                    + "/elsewhere\r\nContent-Length: 0\r\n\r\n");
            case OTHER_DEVICE -> write(out, "HTTP/1.1 404 Not Found\r\nContent-Length: 13\r\n\r\n<html></html>");
            case SERVER_ERROR -> write(out, "HTTP/1.1 500 Internal Server Error\r\nContent-Length: 0\r\n\r\n");
            case UNAVAILABLE -> write(out, "HTTP/1.1 503 Service Unavailable\r\nContent-Length: 0\r\n\r\n");
            case BAD_REQUEST -> write(out, "HTTP/1.1 400 Bad Request\r\nContent-Length: 0\r\n\r\n");
            case FORBIDDEN -> write(out, "HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\n\r\n");
            case OK_WITHOUT_BODY -> write(out, "HTTP/1.1 200 OK\r\n\r\n");
            case OK_EMPTY -> write(out, "HTTP/1.1 200 OK\r\nContent-Length: 0\r\n\r\n");
            case OK_WITH_ZERO, OK_WITH_ERROR -> {
                String xml = "<respose_info><error_code>" + (behavior == Behavior.OK_WITH_ERROR ? 5 : 0)
                        + "</error_code></respose_info>";
                write(out, "HTTP/1.1 200 OK\r\nContent-Length: " + xml.length() + "\r\n\r\n" + xml);
            }
            case REQUEST_TIMEOUT -> write(out, "HTTP/1.1 408 Request Timeout\r\nContent-Length: 0\r\n\r\n");
        }
    }

    private void normal(OutputStream out, Step step) throws IOException {
        if (step == Step.UPLOAD) {
            write(out, "HTTP/1.1 204 No Content\r\n\r\n");
            return;
        }
        byte[] body = (step == Step.INFO ? info : status()).getBytes(StandardCharsets.UTF_8);
        switch (framing) {
            case LENGTH -> write(out, "HTTP/1.1 200 OK\r\nContent-Length: " + body.length + "\r\n\r\n");
            case CHUNKED -> write(out, "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n"
                    + Integer.toHexString(body.length) + "\r\n");
            case CLOSE -> write(out, "HTTP/1.1 200 OK\r\nConnection: close\r\n\r\n");
        }
        out.write(body);
        if (framing == Framing.CHUNKED) {
            write(out, "\r\n0\r\n\r\n");
        }
        out.flush();
    }

    private String status() {
        StringBuilder names = new StringBuilder();
        files.forEach(name -> names.append("<file_name>").append(name).append("</file_name>"));
        return "<respose_info><respose_status><error_code>" + errorCode + "</error_code></respose_status>"
                + "<data_path><upload_size>4194304</upload_size><upload_freesize>" + free
                + "</upload_freesize></data_path><files>" + names + "</files></respose_info>";
    }

    private void store(String head, byte[] body) {
        Matcher boundary = Pattern.compile("boundary=([^\r\n]+)").matcher(head);
        if (!boundary.find()) {
            return;
        }
        String text = new String(body, StandardCharsets.ISO_8859_1);
        int file = text.indexOf("name=\"myfile\"");
        int start = text.indexOf("\r\n\r\n", file) + 4;
        int end = text.indexOf("\r\n--" + boundary.group(1) + "--\r\n", start);
        byte[] design = text.substring(start, end).getBytes(StandardCharsets.ISO_8859_1);
        designs.add(design);
        files.add((32770 + designs.size() - 1) + ".PES");
        free -= design.length;
    }

    private static String head(InputStream in) throws IOException {
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        for (int b = in.read(); b >= 0; b = in.read()) {
            head.write(b);
            if (head.toString(StandardCharsets.ISO_8859_1).endsWith("\r\n\r\n")) {
                return head.toString(StandardCharsets.ISO_8859_1);
            }
        }
        return "";
    }

    private static void write(OutputStream out, String text) throws IOException {
        out.write(text.getBytes(StandardCharsets.ISO_8859_1));
        out.flush();
    }

    private static void trickle(OutputStream out) throws IOException, InterruptedException {
        write(out, "HTTP/1.1 200 OK\r\nX: ");
        for (int i = 0; i < 600; i++) {
            Thread.sleep(100);
            write(out, "x");
        }
    }

    private static void huge(OutputStream out, String start) throws IOException {
        write(out, start);
        String block = "x".repeat(8192);
        for (int i = 0; i < 1000; i++) {
            write(out, block);
        }
    }
}
