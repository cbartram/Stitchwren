// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.usb;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PropertyListTest {
    private static Map<?, ?> parse(String xml) throws IOException {
        return PropertyList.parse(xml.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void readsTheKindsOfValuesAndNeverLoadsTheDtd() throws IOException {
        // Nothing is at this address, so reading it would fail.
        String xml = "<!DOCTYPE plist SYSTEM \"file:///no/such/file.dtd\">"
                + "<plist><dict><key>a</key><array><integer>5</integer><true/><false/></array></dict></plist>";

        assertThat(parse(xml)).isEqualTo(Map.of("a", List.of(5L, true, false)));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "<!DOCTYPE plist [<!ENTITY x SYSTEM \"file:///etc/passwd\">]><plist><dict><key>a</key><string>&x;</string>"
                + "</dict></plist>",
        "<!DOCTYPE plist [<!ENTITY x \"boom\">]><plist><dict><key>a</key><string>&x;</string></dict></plist>",
        "<plist><dict><key>a</key></dict></plist>",
        "<plist><dict><key>a</key><integer>five</integer></dict></plist>",
        "<plist><dict><key>a</key><true/><key>a</key><false/></dict></plist>",
        "<plist><array/></plist>",
        "<plist><dict><key>a</key><other/></dict></plist>",
        "<plist><dict>",
        ""
    })
    void refusesWhatItDoesNotTrust(String xml) {
        assertThatThrownBy(() -> parse(xml)).isInstanceOf(IOException.class);
    }

    @Test
    void refusesDeepNesting() {
        String xml = "<plist><dict><key>a</key>" + "<array>".repeat(5000) + "</array>".repeat(5000) + "</dict></plist>";

        assertThatThrownBy(() -> parse(xml)).isInstanceOf(IOException.class);
    }
}
