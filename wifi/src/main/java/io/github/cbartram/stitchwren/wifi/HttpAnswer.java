// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One answer of HTTP/1.1, read with limits, since a device may send anything.
 *
 * @param head          the status line and the headers
 * @param endsWithClose whether only the end of the connection marked the end of the body, so that it may be cut off
 */
record HttpAnswer(int status, String head, byte[] body, boolean endsWithClose) {
    static final int LARGEST_HEAD = 16 * 1024;
    static final int LARGEST_BODY = 512 * 1024;
    private static final Pattern STATUS_LINE = Pattern.compile("HTTP/1\\.[01] (\\d{3})(?: .*)?");

    static HttpAnswer read(InputStream in) throws IOException {
        int[] headLeft = {LARGEST_HEAD};
        while (true) {
            StringBuilder head = new StringBuilder();
            String line = line(in, headLeft);
            Matcher statusLine = STATUS_LINE.matcher(line);
            if (!statusLine.matches()) {
                throw new DamagedAnswerException("it doesn't speak HTTP");
            }
            int status = Integer.parseInt(statusLine.group(1));
            long length = -1;
            boolean chunked = false;
            while (!line.isEmpty()) {
                head.append(line).append('\n');
                line = line(in, headLeft);
                int colon = line.indexOf(':');
                if (colon > 0) {
                    String name = line.substring(0, colon).strip().toLowerCase(Locale.ROOT);
                    String value = line.substring(colon + 1).strip();
                    if (name.equals("content-length")) {
                        long announced = length(value);
                        if (length >= 0 && length != announced) {
                            throw new DamagedAnswerException("it gives two lengths");
                        }
                        length = announced;
                    } else if (name.equals("transfer-encoding")) {
                        chunked = value.toLowerCase(Locale.ROOT).endsWith("chunked");
                    }
                }
            }
            if (status >= 100 && status < 200) {
                continue;
            }
            if (status == 204 || status == 304) {
                return new HttpAnswer(status, head.toString(), new byte[0], false);
            }
            if (chunked) {
                return new HttpAnswer(status, head.toString(), chunks(in), false);
            }
            if (length >= 0) {
                return new HttpAnswer(status, head.toString(), exactly(in, length), false);
            }
            return new HttpAnswer(status, head.toString(), toTheEnd(in), true);
        }
    }

    private static long length(String value) throws DamagedAnswerException {
        if (!value.matches("\\d{1,12}")) {
            throw new DamagedAnswerException("its length isn't a number");
        }
        return Long.parseLong(value);
    }

    private static String line(InputStream in, int[] left) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        while (true) {
            int b = in.read();
            if (b < 0) {
                throw new DamagedAnswerException("the connection ended before the answer was complete");
            }
            if (--left[0] < 0) {
                throw new DamagedAnswerException("its headers are too long");
            }
            if (b == '\n') {
                String text = line.toString(StandardCharsets.ISO_8859_1);
                return text.endsWith("\r") ? text.substring(0, text.length() - 1) : text;
            }
            line.write(b);
        }
    }

    private static byte[] exactly(InputStream in, long length) throws IOException {
        if (length > LARGEST_BODY) {
            throw new DamagedAnswerException("it is too large");
        }
        byte[] body = in.readNBytes((int) length);
        if (body.length < length) {
            throw new DamagedAnswerException("it is cut off");
        }
        return body;
    }

    private static byte[] chunks(InputStream in) throws IOException {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        int[] framingLeft = {LARGEST_HEAD * 4};
        while (true) {
            String size = line(in, framingLeft).split(";", 2)[0].strip();
            if (!size.matches("[0-9A-Fa-f]{1,7}")) {
                throw new DamagedAnswerException("a part of it has no size");
            }
            int length = Integer.parseInt(size, 16);
            if (length == 0) {
                while (!line(in, framingLeft).isEmpty()) {
                    // Headers after the body are not needed.
                }
                return body.toByteArray();
            }
            if (body.size() + length > LARGEST_BODY) {
                throw new DamagedAnswerException("it is too large");
            }
            body.writeBytes(exactly(in, length));
            if (!line(in, framingLeft).isEmpty()) {
                throw new DamagedAnswerException("a part of it is longer than it says");
            }
        }
    }

    private static byte[] toTheEnd(InputStream in) throws IOException {
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        try {
            for (int read = in.read(buffer); read >= 0; read = in.read(buffer)) {
                if (body.size() + read > LARGEST_BODY) {
                    throw new DamagedAnswerException("it is too large");
                }
                body.write(buffer, 0, read);
            }
        } catch (DamagedAnswerException e) {
            throw e;
        } catch (IOException e) {
            // A machine may drop the connection without ending the encryption. Whether the body is whole is for the
            // reader of the body to tell.
        }
        return body.toByteArray();
    }
}
