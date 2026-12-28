// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi;

import io.github.cbartram.stitchwren.wifi.MachineStatus.RequestForm;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.function.Supplier;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * The three requests that a machine understands, as bytes. They follow mac-stitch-drop and Ember Bridge, and the
 * second {@link RequestForm} follows ZigZag, see NOTICE.md and docs/machine-wifi.md.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class MachineRequests {
    static final String USER_AGENT = "Design Database Transfer";
    private static final String SEWING_PATH = "/sewing/sewing.cgi";
    private static final String BOUNDARY_DASHES = "-".repeat(27);
    private static final int LONGEST_NAME = 100;

    /**
     * @param head    the request line and the headers, with the empty line at the end
     * @param shown   the body as text, without the bytes of a design
     */
    record Request(String head, byte[] body, String shown) {
    }

    static Request info(String host) {
        return new Request(head("GET /info", host, "Connection: close\r\n"), new byte[0], "");
    }

    /**
     * @param hex gives 12 random hex digits for the boundary of the multipart form
     */
    static Request status(String host, RequestForm form, Supplier<String> hex) {
        String parameters = parameters(form, 2);
        if (form == RequestForm.FORM) {
            byte[] body = ascii(parameters);
            return new Request(head("POST " + SEWING_PATH, host, "Content-Type: application/x-www-form-urlencoded\r\n"
                    + "Content-Length: " + body.length + "\r\nConnection: close\r\n"), body, parameters);
        }
        String boundary = BOUNDARY_DASHES + hex.get();
        String body = part(boundary, form, parameters) + "--" + boundary + "--\r\n";
        return new Request(head("POST " + SEWING_PATH, host, "Content-Type: multipart/form-data;boundary=" + boundary
                + "\r\nContent-Length: " + body.length() + "\r\nConnection: close\r\n"), ascii(body), body);
    }

    /**
     * The design as a form of two parts, with no space after the colons and semicolons inside the parts.
     *
     * @param form the form that the status question worked in
     * @param hex  gives 12 random hex digits for the boundary, and is asked again while the design holds the boundary
     */
    static Request upload(String host, RequestForm form, String fileName, byte[] design, Supplier<String> hex) {
        String boundary;
        do {
            boundary = BOUNDARY_DASHES + hex.get();
        } while (contains(design, ascii(boundary)));
        String before = part(boundary, form, parameters(form, 3))
                + "--" + boundary + "\r\n"
                + "Content-Disposition:form-data;name=\"myfile\";filename=\"" + safeName(fileName) + "\"\r\n"
                + "Content-Type:application/octet-stream\r\n\r\n";
        String after = "\r\n--" + boundary + "--\r\n";
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.writeBytes(ascii(before));
        body.writeBytes(design);
        body.writeBytes(ascii(after));
        String head = head("POST " + SEWING_PATH, host, "Content-Type: multipart/form-data;boundary=" + boundary
                + "\r\nContent-Length: " + body.size()
                + "\r\nAccept-Encoding: gzip,deflate\r\nConnection: Keep-Alive\r\n");
        return new Request(head, body.toByteArray(),
                before + "(the design, " + design.length + " bytes, not shown)" + after);
    }

    private static String parameters(RequestForm form, int state) {
        String version = form == RequestForm.MULTIPART ? "120" : state == 2 ? "1.2.0" : "100";
        return "req_sessionid=0&req_appid=23&req_appver=" + version + "&req_appstate=" + state;
    }

    private static String part(String boundary, RequestForm form, String parameters) {
        String type = form == RequestForm.MULTIPART ? "text/plain" : "application/x-www-form-urlencoded";
        return "--" + boundary + "\r\n"
                + "Content-Disposition:form-data;name=\"req_parameter\";filename=\"req_parameter\"\r\n"
                + "Content-Type:" + type + "\r\n\r\n"
                + parameters + "\r\n";
    }

    /** Only characters that can't end the quoted name or the header. */
    static String safeName(String name) {
        String safe = name.replaceAll("[^A-Za-z0-9._-]", "_");
        if (safe.length() > LONGEST_NAME) {
            safe = safe.substring(safe.length() - LONGEST_NAME);
        }
        return safe.isEmpty() ? "design" : safe;
    }

    private static String head(String line, String host, String more) {
        return line + " HTTP/1.1\r\nHost: " + host + "\r\nUser-Agent: " + USER_AGENT
                + "\r\nAccept-Language: 1046\r\nCache-Control: no-cache\r\n" + more + "\r\n";
    }

    private static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }

    private static boolean contains(byte[] data, byte[] part) {
        for (int i = 0; i <= data.length - part.length; i++) {
            if (Arrays.equals(data, i, i + part.length, part, 0, part.length)) {
                return true;
            }
        }
        return false;
    }
}
