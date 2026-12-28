// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.cbartram.stitchwren.wifi.MachineStatus.RequestForm;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Iterator;
import org.junit.jupiter.api.Test;

class MachineRequestsTest {
    @Test
    void writesTheDesignAsTheCapturesShowIt() {
        MachineRequests.Request request = MachineRequests.upload("192.168.1.50", RequestForm.FORM, "rose.pes",
                "#PES0001".getBytes(StandardCharsets.US_ASCII), () -> "0123456789ab");

        assertThat(new String(request.body(), StandardCharsets.US_ASCII)).isEqualTo("""
                -----------------------------0123456789ab\r
                Content-Disposition:form-data;name="req_parameter";filename="req_parameter"\r
                Content-Type:application/x-www-form-urlencoded\r
                \r
                req_sessionid=0&req_appid=23&req_appver=100&req_appstate=3\r
                -----------------------------0123456789ab\r
                Content-Disposition:form-data;name="myfile";filename="rose.pes"\r
                Content-Type:application/octet-stream\r
                \r
                #PES0001\r
                -----------------------------0123456789ab--\r
                """);
        assertThat(request.head()).startsWith("POST /sewing/sewing.cgi HTTP/1.1\r\nHost: 192.168.1.50\r\n")
                .contains("\r\nContent-Type: multipart/form-data;boundary=---------------------------0123456789ab\r\n",
                        "\r\nContent-Length: " + request.body().length + "\r\n")
                .endsWith("\r\n\r\n")
                .doesNotContain("chunked", "Expect");
    }

    @Test
    void takesAnotherBoundaryWhileTheDesignHoldsIt() {
        Iterator<String> hex = List.of("000000000000", "111111111111").iterator();
        byte[] design = ("x" + "-".repeat(27) + "000000000000y").getBytes(StandardCharsets.US_ASCII);

        MachineRequests.Request request = MachineRequests.upload("h", RequestForm.FORM, "a.pes", design, hex::next);

        assertThat(request.head()).contains("boundary=" + "-".repeat(27) + "111111111111");
    }

    @Test
    void aNameCanNotLeaveItsHeader() {
        assertThat(MachineRequests.safeName("a\"\r\nX: é.pes")).isEqualTo("a___X___.pes");
        assertThat(MachineRequests.safeName("")).isEqualTo("design");
        assertThat(MachineRequests.safeName("a".repeat(500) + ".pes")).hasSize(100).endsWith(".pes");
    }

    @Test
    void asksForStatusAsAForm() {
        MachineRequests.Request request = MachineRequests.status("10.0.0.2", RequestForm.FORM, () -> "");

        assertThat(new String(request.body(), StandardCharsets.US_ASCII))
                .isEqualTo("req_sessionid=0&req_appid=23&req_appver=1.2.0&req_appstate=2");
    }

    @Test
    void writesBothQuestionsAsZigZagDoesForTheOtherFirmware() {
        String dashes = "-".repeat(27) + "0123456789ab";
        String parameters = "--" + dashes + "\r\n"
                + "Content-Disposition:form-data;name=\"req_parameter\";filename=\"req_parameter\"\r\n"
                + "Content-Type:text/plain\r\n\r\n"
                + "req_sessionid=0&req_appid=23&req_appver=120&req_appstate=";

        MachineRequests.Request status = MachineRequests.status("h", RequestForm.MULTIPART, () -> "0123456789ab");
        MachineRequests.Request upload = MachineRequests.upload("h", RequestForm.MULTIPART, "a.pes",
                "#PES".getBytes(StandardCharsets.US_ASCII), () -> "0123456789ab");

        assertThat(new String(status.body(), StandardCharsets.US_ASCII))
                .isEqualTo(parameters + "2\r\n--" + dashes + "--\r\n");
        assertThat(status.head()).contains("Content-Type: multipart/form-data;boundary=" + dashes + "\r\n",
                "Content-Length: " + status.body().length + "\r\n");
        assertThat(new String(upload.body(), StandardCharsets.US_ASCII))
                .startsWith(parameters + "3\r\n--" + dashes + "\r\n")
                .endsWith("#PES\r\n--" + dashes + "--\r\n");
    }
}
