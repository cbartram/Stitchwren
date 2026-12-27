// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads what a machine answers. The status is XML with a misspelled root, so its tags are picked out and no XML parser
 * is used, which could be made to load other documents.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class MachineAnswers {
    private static final int LONGEST_TEXT = 100;
    private static final int MOST_DESIGNS = 1000;
    private static final int LONGEST_SIDE = 20_000;
    private static final Pattern ROOT = Pattern.compile("<([A-Za-z_][\\w.-]*)");

    /** Empty when the JSON isn't that of a machine that takes designs. */
    static Optional<MachineInfo> info(byte[] body) {
        try {
            return machine(JsonMapper.shared().readTree(body));
        } catch (JacksonException e) {
            // Also a number too large to be read ends here.
            return Optional.empty();
        }
    }

    private static Optional<MachineInfo> machine(JsonNode json) {
        if (json == null || !json.path("apis").has("pedxml")) {
            return Optional.empty();
        }
        JsonNode features = json.path("features");
        return Optional.of(new MachineInfo(text(json.path("model")), text(json.path("name")),
                text(json.path("version")), text(json.path("serial")), text(json.path("machine-id")),
                millimeters(features.path("embwidth")), millimeters(features.path("embheight")),
                positive(features.path("postsize"))));
    }

    private static String text(JsonNode node) {
        return node.isString() || node.isNumber() ? Printable.of(node.asString(), LONGEST_TEXT) : "";
    }

    /** The machine gives its sewing field in 0.1 mm. A side of more than 2 m is no field. */
    private static OptionalDouble millimeters(JsonNode node) {
        double units = node.isNumber() ? node.doubleValue() : 0;
        return units > 0 && units <= LONGEST_SIDE ? OptionalDouble.of(units / 10) : OptionalDouble.empty();
    }

    private static OptionalLong positive(JsonNode node) {
        return node.isIntegralNumber() && node.canConvertToLong() && node.longValue() > 0
                ? OptionalLong.of(node.longValue())
                : OptionalLong.empty();
    }

    /**
     * @param errorCode 0 when the machine agrees. The sources don't say what other numbers mean
     */
    record StatusAnswer(long errorCode, MachineStatus status) {
    }

    /**
     * Empty when there is no error code, or when the body may be cut off.
     *
     * @param endsWithClose whether the body must end with its root tag to count as whole
     */
    static Optional<StatusAnswer> status(byte[] body, boolean endsWithClose) {
        String xml = new String(body, StandardCharsets.UTF_8);
        if (endsWithClose && !whole(xml)) {
            return Optional.empty();
        }
        OptionalLong code = number(xml, "error_code");
        if (code.isEmpty()) {
            return Optional.empty();
        }
        List<String> designs = all(xml, "file_name").stream()
                .map(name -> Printable.of(name, LONGEST_TEXT))
                .toList();
        return Optional.of(new StatusAnswer(code.getAsLong(), new MachineStatus(number(xml, "upload_size"),
                number(xml, "upload_freesize"), designs)));
    }

    private static boolean whole(String xml) {
        Matcher root = ROOT.matcher(xml);
        return root.find() && xml.strip().endsWith("</" + root.group(1) + ">");
    }

    private static OptionalLong number(String xml, String tag) {
        List<String> found = all(xml, tag);
        return !found.isEmpty() && found.getFirst().matches("\\d{1,18}")
                ? OptionalLong.of(Long.parseLong(found.getFirst()))
                : OptionalLong.empty();
    }

    private static List<String> all(String xml, String tag) {
        String open = "<" + tag + ">";
        String close = "</" + tag + ">";
        List<String> found = new ArrayList<>();
        int from = xml.indexOf(open);
        while (from >= 0 && found.size() < MOST_DESIGNS) {
            int start = from + open.length();
            int end = xml.indexOf(close, start);
            if (end < 0) {
                break;
            }
            found.add(xml.substring(start, end).strip());
            from = xml.indexOf(open, end);
        }
        return found;
    }
}
