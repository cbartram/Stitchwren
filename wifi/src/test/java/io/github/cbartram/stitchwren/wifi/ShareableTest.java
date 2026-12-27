// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ShareableTest {
    private static String body(String text) {
        return Shareable.body(text.getBytes(StandardCharsets.UTF_8)).orElse("can't be read");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "<a><serial>SECRET</serial></a>", "<a name=\"SECRET\"/>", "<a><!-- SECRET --></a>", "<![CDATA[SECRET]]>",
        "<file_name>SECRET.PES</file_name>", "<error_code>SECRET</error_code>", "<a>< SECRET ></a>", "<SECRET",
        "{\"serial\":\"SECRET\"}", "[\"SECRET\"]", "{\"version\":{\"x\":\"SECRET\"}}",
        "{\"other\":{\"x\":\"SECRET\"}}", "{\"apis\":{\"x\":[\"SECRET\"]}}"
    })
    void hidesWhatItDoesNotKnow(String text) {
        assertThat(body(text)).doesNotContain("SECRET");
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"serial\":\"SECRET\"", "SECRET"})
    void saysWhenABodyCanNotBeRead(String text) {
        assertThat(body(text)).isEqualTo("can't be read");
    }

    @Test
    void hidesUnknownHeaders() {
        assertThat(Shareable.head("HTTP/1.1 200 OK\nServer: debut/1.20\nX-Serial: SECRET\n"))
                .contains("Server: debut/1.20", "X-Serial: (hidden, 6 characters)")
                .doesNotContain("SECRET");
    }

    @Test
    void showsACertificateNameOfModelAndFirmwareOnly() {
        assertThat(Shareable.subject("CN=56\\;2\\;1\\;1.73.local")).contains("1.73");
        assertThat(Shareable.subject("CN=U12345678.local")).isEqualTo("(hidden, 18 characters)");
    }
}
