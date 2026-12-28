// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi;

import io.github.cbartram.stitchwren.files.Prepared;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import javax.net.ssl.SSLException;

/**
 * Asks a Brother machine in the home network who it is and how much room it has, and sends it a design. Every call
 * blocks until it is done and looks the address up once. The question about the memory may be asked twice, in two forms.
 * A design is never sent twice.
 */
public final class MachineClient {
    private static final int PORT = 443;

    private final CertificateMemory memory;
    private final Network network;
    private final Timeouts timeouts;
    private final Consumer<String> trace;
    private final Consumer<String> contacted;

    /** Where connections may go. Only tests have another one than {@link Network#HOME}. */
    record Network(Resolver resolver, Predicate<InetAddress> allowed, int port) {
        static final Network HOME = new Network(InetAddress::getAllByName, HomeNetwork::allows, PORT);
    }

    interface Resolver {
        InetAddress[] resolve(String host) throws UnknownHostException;
    }

    public MachineClient(CertificateMemory memory) {
        this(memory, Network.HOME, Timeouts.DEFAULT, line -> { }, address -> { });
    }

    MachineClient(CertificateMemory memory, Network network) {
        this(memory, network, Timeouts.DEFAULT, line -> { }, address -> { });
    }

    private MachineClient(CertificateMemory memory, Network network, Timeouts timeouts, Consumer<String> trace,
                          Consumer<String> contacted) {
        this.memory = Objects.requireNonNull(memory);
        this.network = network;
        this.timeouts = timeouts;
        this.trace = trace;
        this.contacted = contacted;
    }

    public MachineClient withTimeouts(Timeouts other) {
        return new MachineClient(memory, network, other, trace, contacted);
    }

    /**
     * Gets every line that goes to the machine and comes back, without the bytes of a design. Values that may name the
     * machine or its owner are hidden, so that the lines can be shared.
     */
    public MachineClient withTrace(Consumer<String> lines) {
        return new MachineClient(memory, network, timeouts, lines, contacted);
    }

    /** Gets the address that is about to be contacted, when it isn't written as the person typed it. */
    public MachineClient withAddressNotice(Consumer<String> addresses) {
        return new MachineClient(memory, network, timeouts, trace, addresses);
    }

    /**
     * Allows the old encryption of the machines. A program that uses TLS for other things has to call this first; every
     * other call does it by itself.
     *
     * @return false when Java had set up its TLS before, so that no machine can be reached in this run
     */
    public static boolean prepareEncryption() {
        return OldEncryption.allow();
    }

    public Reply<MachineInfo> info(String address) {
        try {
            Session session = session(address, false, null);
            MachineInfo info = askInfo(session);
            return new Reply.Answered<>(info, session.certificate);
        } catch (Stop stop) {
            return new Reply.Failed<>(stop.failure);
        }
    }

    public Reply<MachineStatus> status(String address) {
        try {
            Session session = session(address, false, null);
            MachineStatus status = askStatus(session);
            return new Reply.Answered<>(status, session.certificate);
        } catch (Stop stop) {
            return new Reply.Failed<>(stop.failure);
        }
    }

    public SendResult send(String address, Prepared design) {
        return send(address, design, null);
    }

    /**
     * Sends a design, after asking the machine who it is and how much room it has.
     *
     * @param acceptedFingerprint the certificate that the person allowed although another one was remembered, as given
     *                            by {@link Failure.CertificateChanged}, or null
     */
    public SendResult send(String address, Prepared design, String acceptedFingerprint) {
        return send(address, design, acceptedFingerprint, info -> Optional.empty());
    }

    /**
     * The same, but the send only goes on when {@code objection} has nothing against what the machine says about itself.
     * That answer came on a connection with the certificate of all others of this send.
     */
    public SendResult send(String address, Prepared design, String acceptedFingerprint,
                           Function<MachineInfo, Optional<Failure>> objection) {
        return send(address, design, acceptedFingerprint, objection, SendProgress.NONE);
    }

    /** The same, and {@code progress} hears how far it is. Nothing that it throws changes the send. */
    public SendResult send(String address, Prepared design, String acceptedFingerprint,
                           Function<MachineInfo, Optional<Failure>> objection, SendProgress progress) {
        SendProgress listener = new Harmless(progress);
        if (!design.canBeSaved()) {
            return new SendResult.NotSent(new Failure.DesignHasErrors(design.findings()));
        }
        byte[] bytes = design.checkedBytes();
        Session session;
        MachineStatus before;
        Connection upload;
        MachineRequests.Request request;
        try {
            session = session(address, true, acceptedFingerprint);
            listener.asking();
            MachineInfo info = askInfo(session);
            Optional<Failure> against = objection.apply(info);
            if (against.isPresent()) {
                throw new Stop(against.get());
            }
            checkField(info, design);
            if (info.largestFile().isPresent() && bytes.length > info.largestFile().getAsLong()) {
                throw new Stop(new Failure.TooLarge(bytes.length, info.largestFile().getAsLong()));
            }
            before = askStatus(session);
            long free = before.freeBytes()
                    .orElseThrow(() -> new Stop(new Failure.BadAnswer("it doesn't say how much room there is")));
            if (bytes.length > free) {
                throw new Stop(new Failure.NoRoom(bytes.length, free));
            }
            request = MachineRequests.upload(session.host, session.form, design.fileName(), bytes,
                    MachineClient::randomHex);
            upload = connect(session, timeouts.upload());
            if (!listener.mayUpload()) {
                upload.close();
                throw new Stop(new Failure.Refused("The send was stopped before the design left."));
            }
        } catch (Stop stop) {
            return new SendResult.NotSent(stop.failure);
        }
        // From here on, only a clear answer of the machine says what happened.
        try (upload) {
            traceRequest(request);
            Connection.Exchange exchange = exchange(upload, request, listener);
            return notAccepted(exchange).orElseGet(
                    () -> new SendResult.Accepted(newName(session, before), session.certificate));
        } catch (IOException e) {
            trace("! " + e);
            return new SendResult.Uncertain(describe(e));
        } catch (RuntimeException e) {
            // The design may be there, whatever went wrong in this program.
            return new SendResult.Uncertain(Printable.of(e.toString(), 200));
        }
    }

    /** The machine knows its sewing field better than a profile does. */
    private static void checkField(MachineInfo info, Prepared design) throws Stop {
        var bounds = design.plan().bounds();
        if (bounds.isEmpty()) {
            return;
        }
        double width = bounds.get().width();
        double height = bounds.get().height();
        // Files hold steps of 0.1 mm.
        if (info.fieldWidth().isPresent() && width > info.fieldWidth().getAsDouble() + 0.05
                || info.fieldHeight().isPresent() && height > info.fieldHeight().getAsDouble() + 0.05) {
            throw new Stop(new Failure.FieldTooSmall(width, height, info.fieldWidth(), info.fieldHeight()));
        }
    }

    /**
     * How a send ended when the answer doesn't say that the machine took the design. From the first byte of the design
     * on, only HTTP 204 or the error code 0 after the whole design are clear. Nobody knows what a machine kept when it
     * answers anything else, also a refusal before it had everything.
     */
    static Optional<SendResult> notAccepted(Connection.Exchange exchange) {
        HttpAnswer answer = exchange.answer();
        int status = answer.status();
        if (exchange.sentWhole() && status == 204) {
            return Optional.empty();
        }
        String said = "the machine answered HTTP " + status;
        // A time limit of the machine is no refusal of the design.
        boolean refused = status >= 400 && status < 500 && status != 408;
        if (status == 200) {
            var xml = MachineAnswers.status(answer.body(), answer.endsWithClose());
            if (exchange.sentWhole() && xml.isPresent() && xml.get().errorCode() == 0) {
                return Optional.empty();
            }
            refused = xml.isPresent() && xml.get().errorCode() != 0;
            said += xml.map(code -> " with its error code " + code.errorCode())
                    .orElse(" without saying whether it took the design");
        }
        if (!exchange.sentWhole()) {
            said += " before it had the whole design";
        }
        if (status == 500) {
            said += ". It had just answered the question about its memory. Keep what --verbose printed for us, and "
                    + "don't send again only to get it";
        }
        return Optional.of(new SendResult.Uncertain(said, refused));
    }

    /**
     * The one design that wasn't there before. It is asked once, in the form that the machine answered before, and
     * everything about it has to fit into a few seconds. Whatever goes wrong changes nothing about the send.
     */
    private Optional<String> newName(Session session, MachineStatus before) {
        try (Connection connection = connect(session, timeouts.name(), true)) {
            var request = MachineRequests.status(session.host, session.form, MachineClient::randomHex);
            traceRequest(request);
            HttpAnswer answer = exchange(connection, request, SendProgress.NONE).answer();
            if (answer.status() != 200) {
                return Optional.empty();
            }
            var now = MachineAnswers.status(answer.body(), answer.endsWithClose())
                    .filter(status -> status.errorCode() == 0);
            if (now.isEmpty()) {
                return Optional.empty();
            }
            List<String> added = new ArrayList<>(now.get().status().designs());
            before.designs().forEach(added::remove);
            return added.size() == 1 ? Optional.of(added.getFirst()) : Optional.empty();
        } catch (Stop | IOException | RuntimeException e) {
            return Optional.empty();
        }
    }

    /** A listener is somebody else's code. What it throws must not end a send or change how it ended. */
    private record Harmless(SendProgress listener) implements SendProgress {
        /** A listener that fails here hasn't said yes, and nothing of the design has left. */
        @Override
        public boolean mayUpload() {
            try {
                return listener.mayUpload();
            } catch (Throwable e) {
                return false;
            }
        }

        @Override
        public void asking() {
            quietly(listener::asking);
        }

        @Override
        public void sending(long sent, long total) {
            quietly(() -> listener.sending(sent, total));
        }

        @Override
        public void waiting() {
            quietly(listener::waiting);
        }

        private static void quietly(Runnable call) {
            try {
                call.run();
            } catch (Throwable e) {
                // Also an Error: after the upload, the caller has to get a result.
            }
        }
    }

    /** One call of this client: one address, and one certificate for all its connections. */
    private static final class Session {
        private final String machine;
        private final String host;
        private final InetAddress address;
        private final boolean sending;
        private final String accepted;
        private Certificate certificate;
        private MachineStatus.RequestForm form = MachineStatus.RequestForm.FORM;
        private boolean formFound;

        private Session(String machine, InetAddress address, boolean sending, String accepted) {
            this.machine = machine;
            this.address = address;
            this.sending = sending;
            this.accepted = accepted;
            String literal = address.getHostAddress();
            // An address of IPv6 stands in brackets, and its zone only counts on this computer.
            this.host = literal.contains(":") ? "[" + literal.split("%", 2)[0] + "]" : literal;
        }
    }

    /** The end of a call, with what to tell. */
    private static final class Stop extends Exception {
        private final transient Failure failure;

        private Stop(Failure failure) {
            super(null, null, false, false);
            this.failure = failure;
        }
    }

    private Session session(String typed, boolean sending, String accepted) throws Stop {
        String name = typed.strip();
        if (name.startsWith("[") && name.endsWith("]")) {
            name = name.substring(1, name.length() - 1);
        }
        boolean onePart = name.indexOf(':') >= 0 && name.indexOf(':') == name.lastIndexOf(':');
        if (name.isEmpty() || name.contains("/") || name.contains(" ") || onePart) {
            throw new Stop(new Failure.AddressRefused("\"" + Printable.of(typed, 100)
                    + "\" isn't an address. Give only the numbers, such as 192.168.1.50."));
        }
        InetAddress[] found;
        try {
            found = network.resolver().resolve(name);
        } catch (UnknownHostException e) {
            throw new Stop(new Failure.NotReached("There is no address for " + Printable.of(name, 100) + "."));
        }
        InetAddress address = Arrays.stream(found)
                .filter(network.allowed())
                // Machines are known to use IPv4.
                .min(Comparator.comparingInt(a -> a.getAddress().length))
                .orElseThrow(() -> new Stop(new Failure.AddressRefused(Printable.of(typed, 100)
                        + " isn't an address in a home network. Stitchwren only talks to machines in your own network, "
                        + "such as 192.168.x.x or 10.x.x.x.")));
        if (!OldEncryption.allow()) {
            throw new Stop(new Failure.EncryptionUnavailable());
        }
        if (!address.getHostAddress().equals(name)) {
            contacted.accept(address.getHostAddress());
        }
        return new Session(machineName(name), address, sending, accepted);
    }

    /** One spelling for one address, so that its certificate is found again. */
    private static String machineName(String name) {
        try {
            return InetAddress.ofLiteral(name).getHostAddress();
        } catch (IllegalArgumentException e) {
            return name.toLowerCase(Locale.ROOT).replaceAll("\\.$", "");
        }
    }

    private MachineInfo askInfo(Session session) throws Stop {
        HttpAnswer answer = ask(session, MachineRequests.info(session.host), true);
        if (answer.status() != 200) {
            throw new Stop(new Failure.NotABrotherMachine("it answers HTTP " + answer.status() + " to /info."));
        }
        MachineInfo info = MachineAnswers.info(answer.body()).orElseThrow(() -> new Stop(
                new Failure.NotABrotherMachine("its answer to /info doesn't offer to take designs.")));
        remember(session);
        return info;
    }

    private MachineStatus askStatus(Session session) throws Stop {
        HttpAnswer answer = askStatusIn(session);
        // Some firmware only takes the other form, and says 500 to this one. The question changes nothing there.
        if (answer.status() != 500 || session.formFound) {
            return readStatus(session, answer);
        }
        session.form = MachineStatus.RequestForm.MULTIPART;
        try {
            return readStatus(session, askStatusIn(session));
        } catch (Stop stop) {
            throw new Stop(afterBothForms(stop.failure));
        }
    }

    private MachineStatus readStatus(Session session, HttpAnswer answer) throws Stop {
        if (answer.status() != 200) {
            throw new Stop(new Failure.Refused("The machine refused the question about its memory (HTTP "
                    + answer.status() + "). " + Failure.Refused.NEXT_STEP));
        }
        session.formFound = true;
        var status = MachineAnswers.status(answer.body(), answer.endsWithClose()).orElseThrow(
                () -> new Stop(new Failure.BadAnswer("it has no error code, or it is cut off.")));
        if (status.errorCode() != 0) {
            throw new Stop(refused(status.errorCode()));
        }
        remember(session);
        return new MachineStatus(status.status().totalBytes(), status.status().freeBytes(),
                status.status().designs(), session.form);
    }

    /** Says that the second form of the question failed too, whatever way it did. */
    private static Failure afterBothForms(Failure second) {
        String tried = "The machine answered HTTP 500 to the question about its memory. Stitchwren asked again in a "
                + "second form, and that failed too. ";
        String keep = " Keep what --verbose prints for us.";
        return switch (second) {
            case Failure.Refused refused -> new Failure.Refused(tried + refused.message() + keep);
            case Failure.NotReached notReached -> new Failure.NotReached(tried + notReached.message() + keep);
            case Failure.BadAnswer bad -> new Failure.BadAnswer(tried + bad.detail() + keep);
            case Failure.NotABrotherMachine other -> new Failure.BadAnswer(tried + other.detail() + keep);
            // Such as a changed certificate, which has nothing to do with the form.
            default -> second;
        };
    }

    private HttpAnswer askStatusIn(Session session) throws Stop {
        return ask(session, MachineRequests.status(session.host, session.form, MachineClient::randomHex), false);
    }

    private static Failure refused(long code) {
        return new Failure.Refused(
                "The machine answered with its error code " + code + ". " + Failure.Refused.NEXT_STEP);
    }

    private HttpAnswer ask(Session session, MachineRequests.Request request, boolean first) throws Stop {
        try (Connection connection = connect(session, timeouts.answer())) {
            traceRequest(request);
            return exchange(connection, request, SendProgress.NONE).answer();
        } catch (DamagedAnswerException e) {
            trace("! " + e.getMessage());
            String detail = e.getMessage() + ".";
            throw new Stop(first ? new Failure.NotABrotherMachine(detail) : new Failure.BadAnswer(detail));
        } catch (IOException e) {
            trace("! " + e);
            throw new Stop(new Failure.NotReached(
                    "No answer from " + session.address.getHostAddress() + ": " + describe(e) + "."));
        }
    }

    /** One request on a connection, with what came back for the trace. */
    private Connection.Exchange exchange(Connection connection, MachineRequests.Request request,
                                         SendProgress progress) throws IOException {
        try {
            Connection.Exchange exchange = connection.exchange(request, progress);
            traceAnswer(exchange.answer());
            return exchange;
        } catch (IOException e) {
            traceUnread(connection.received());
            throw e;
        }
    }

    /** Connects and compares the certificate. When a send finds a changed one, no request goes out. */
    private Connection connect(Session session, java.time.Duration whole) throws Stop {
        return connect(session, whole, false);
    }

    private Connection connect(Session session, java.time.Duration whole, boolean fromTheStart) throws Stop {
        String address = session.address.getHostAddress();
        trace("Connecting to " + address + ", port " + network.port());
        Connection connection;
        try {
            connection = Connection.open(session.address, network.port(), timeouts.connect(), whole, fromTheStart);
        } catch (SSLException e) {
            trace("! " + e);
            if (String.valueOf(e.getMessage()).contains("parse server certificates")) {
                throw new Stop(new Failure.BadAnswer("Java can't read its certificate, so no connection is possible. "
                        + "This doesn't say that it is another device, see docs/machine-wifi.md."));
            }
            throw new Stop(new Failure.NotABrotherMachine(
                    "the encrypted connection fails: " + describe(e) + "."));
        } catch (IOException e) {
            trace("! " + e);
            throw new Stop(new Failure.NotReached("Can't reach " + address + ": " + describe(e) + "."));
        }
        trace("Encryption " + connection.cipherSuite());
        trace("Certificate " + Shareable.subject(connection.subject()) + ", SHA-256 " + connection.fingerprint());
        try {
            compare(session, connection);
        } catch (Stop stop) {
            connection.close();
            throw stop;
        }
        return connection;
    }

    private void compare(Session session, Connection connection) throws Stop {
        String seen = connection.fingerprint();
        String subject = connection.subject();
        if (session.certificate != null) {
            // Every connection of one call has to be with the same device.
            if (!session.certificate.fingerprint().equals(seen)) {
                throw new Stop(new Failure.CertificateChanged(new Certificate(seen, subject, Certificate.Seen.CHANGED,
                        Optional.of(session.certificate.fingerprint()))));
            }
            return;
        }
        Optional<String> known;
        try {
            known = memory.recall(session.machine);
        } catch (UncheckedIOException e) {
            throw new Stop(new Failure.MemoryUnusable(e.getCause().getMessage()));
        }
        if (known.isEmpty()) {
            session.certificate = new Certificate(seen, subject, Certificate.Seen.FIRST_TIME, Optional.empty());
        } else if (known.get().equals(seen)) {
            session.certificate = new Certificate(seen, subject, Certificate.Seen.UNCHANGED, Optional.empty());
        } else if (session.sending && !seen.equalsIgnoreCase(session.accepted)) {
            throw new Stop(new Failure.CertificateChanged(
                    new Certificate(seen, subject, Certificate.Seen.CHANGED, known)));
        } else {
            session.certificate = new Certificate(seen, subject,
                    session.sending ? Certificate.Seen.ACCEPTED : Certificate.Seen.CHANGED, known);
        }
    }

    /** Only after a machine answered as one, so that no other device is remembered. */
    private void remember(Session session) {
        Certificate certificate = session.certificate;
        if (certificate.seen() != Certificate.Seen.FIRST_TIME && certificate.seen() != Certificate.Seen.ACCEPTED) {
            return;
        }
        try {
            memory.remember(session.machine, certificate.fingerprint());
        } catch (UncheckedIOException e) {
            trace("! The certificate couldn't be saved: " + e.getCause());
            session.certificate = new Certificate(certificate.fingerprint(), certificate.subject(),
                    Certificate.Seen.NOT_REMEMBERED, certificate.previous());
        }
    }

    private static String describe(IOException e) {
        return switch (e) {
            case SocketTimeoutException _ -> "it didn't answer in time";
            case ConnectException _ -> "nothing takes the connection there";
            default -> Printable.of(e.getMessage() == null ? "the connection broke" : e.getMessage(), 200);
        };
    }

    private void traceRequest(MachineRequests.Request request) {
        traceLines("> ", request.head().stripTrailing() + "\n\n" + request.shown());
    }

    private void traceAnswer(HttpAnswer answer) {
        traceLines("< ", Shareable.head(answer.head()));
        Shareable.body(answer.body()).ifPresentOrElse(body -> traceLines("< ", body),
                () -> traceUnread(new String(answer.body(), StandardCharsets.UTF_8)));
    }

    /** What can't be read can't be cleaned of values either, and is just what is needed to find out why. */
    private void traceUnread(String came) {
        if (came.isEmpty()) {
            return;
        }
        trace("! This can't be read. It is shown as it came, and may hold a serial number or a name:");
        traceLines("< ", came.substring(0, Math.min(came.length(), Connection.MOST_RECORDED)));
    }

    private void traceLines(String mark, String text) {
        text.lines().forEach(line -> trace(mark + line));
    }

    private void trace(String line) {
        trace.accept(Printable.of(line, HttpAnswer.LARGEST_BODY));
    }

    private static String randomHex() {
        byte[] bytes = new byte[6];
        new SecureRandom().nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }
}
