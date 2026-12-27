// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;

class MachineAnswersTest {
    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void readsTagsWithoutLoadingAnything() {
        var answer = MachineAnswers.status(bytes("<?xml version=\"1.0\"?><!DOCTYPE a [<!ENTITY x SYSTEM "
                + "\"file:///etc/passwd\">]><respose_info><error_code>0</error_code><upload_freesize>12"
                + "</upload_freesize><file_name>&x;</file_name></respose_info>"), true);

        assertThat(answer).hasValueSatisfying(said -> {
            assertThat(said.status().freeBytes()).hasValue(12);
            assertThat(said.status().totalBytes()).isEmpty();
            assertThat(said.status().designs()).containsExactly("&x;");
        });
    }

    @Test
    void doesNotTakeACutBodyForAWholeOne() {
        byte[] cut = bytes("<respose_info><error_code>0</error_code><files><file_name>1.PES</file_name>");

        assertThat(MachineAnswers.status(cut, true)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "<html></html>", "<error_code>x</error_code>", "<error_code>0",
        "<error_code>99999999999999999999</error_code>"})
    void needsAnErrorCode(String xml) {
        assertThat(MachineAnswers.status(bytes(xml), false)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "[]", "{}", "null", "{\"apis\":[]}", "<html/>", "{\"apis\":{\"pedxml\":1}} x"})
    void onlyAMachineOffersDesignTransfer(String json) {
        assertThat(MachineAnswers.info(bytes(json))).isEmpty();
    }

    @Test
    void makesTextOfTheDeviceHarmless() {
        var info = MachineAnswers.info(bytes(
                "{\"apis\":{\"pedxml\":{}},\"name\":\"a\\u001b[31m\\nb\\u202e\",\"features\":{\"embwidth\":-5}}"));

        assertThat(info).hasValueSatisfying(said -> {
            assertThat(said.name()).isEqualTo("a?[31m?b?");
            assertThat(said.fieldWidth()).isEmpty();
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"1e999999999", "-1e999999999", "123456789012345678901234567890", "\"wide\"", "{}"})
    void hostileNumbersDoNotBreakTheReading(String number) {
        MachineAnswers.info(bytes("{\"model\":" + number + ",\"apis\":{\"pedxml\":{}},\"features\":"
                + "{\"embwidth\":" + number + ",\"embheight\":" + number + ",\"postsize\":" + number + "}}"));
        MachineAnswers.info(bytes("[".repeat(100_000)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"1e999999999", "-1e999999999", "1e300", "123456789012345678901234567890", "0", "-5"})
    void aFieldThatMakesNoSenseCountsAsMissing(String number) {
        var info = MachineAnswers.info(bytes("{\"apis\":{\"pedxml\":{}},\"features\":{\"embwidth\":" + number
                + ",\"embheight\":" + number + "}}"));

        assertThat(info).hasValueSatisfying(said -> {
            assertThat(said.fieldWidth()).isEmpty();
            assertThat(said.fieldHeight()).isEmpty();
        });
    }

    @Test
    void readsBodiesInParts() throws IOException {
        HttpAnswer answer = read("HTTP/1.1 100 Continue\r\n\r\nHTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n"
                + "3\r\nabc\r\n2;x=y\r\nde\r\n0\r\n\r\n");

        assertThat(new String(answer.body(), StandardCharsets.US_ASCII)).isEqualTo("abcde");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "HTTP/1.1 200 OK\r\nContent-Length: 5\r\n\r\nab",
        "HTTP/1.1 200 OK\r\nContent-Length: -1\r\n\r\n",
        "HTTP/1.1 200 OK\r\nContent-Length: 999999999999\r\n\r\n",
        "HTTP/1.1 200 OK\r\nContent-Length: 1\r\nContent-Length: 2\r\n\r\nab",
        "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\nfffffff\r\n",
        "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n3\r\nabc\r\n",
        "HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\nzz\r\n",
        "HTTP/1.1 200 OK\r\n",
        "hello\r\n\r\n"
    })
    void refusesDamagedAnswers(String text) {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> read(text))
                .isInstanceOf(DamagedAnswerException.class);
    }

    @Property
    boolean anyBytesEndInAnAnswerOrADamagedOne(@ForAll byte[] rest) {
        byte[] start = bytes("HTTP/1.1 200 OK\r\n");
        byte[] all = new byte[start.length + rest.length];
        System.arraycopy(start, 0, all, 0, start.length);
        System.arraycopy(rest, 0, all, start.length, rest.length);
        try {
            MachineAnswers.status(HttpAnswer.read(new ByteArrayInputStream(all)).body(), true);
            MachineAnswers.info(rest);
        } catch (DamagedAnswerException e) {
            return true;
        } catch (IOException e) {
            return false;
        }
        return true;
    }

    private static HttpAnswer read(String text) throws IOException {
        return HttpAnswer.read(new ByteArrayInputStream(bytes(text)));
    }
}
