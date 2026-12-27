// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.wifi;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * What a device answered, fit to be shared with others: values that are known to be harmless are shown, and every
 * other one only says how long it is, since it may be a serial number or a name that a person chose.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class Shareable {
    private static final Set<String> HEADERS = Set.of("content-type", "content-length", "transfer-encoding",
            "connection", "server", "date", "cache-control", "pragma", "expires", "keep-alive", "accept-ranges",
            "content-encoding");
    private static final Set<String> FIELDS = Set.of("model", "type", "oem", "version");
    private static final Set<String> GROUPS = Set.of("features", "apis");
    private static final Pattern NUMBER = Pattern.compile("\\d{1,18}");
    private static final Pattern DESIGN_NAME = Pattern.compile("\\d{1,10}\\.[A-Za-z0-9]{1,4}");
    private static final Pattern UPLOAD_PATH = Pattern.compile("/sewing/[a-z]{1,20}\\.cgi");
    /** A tag, a comment or declaration, or the text up to the next one. */
    private static final Pattern PIECE = Pattern.compile("<!--.*?-->|<[^<>]*>|[^<]+|<", Pattern.DOTALL);
    private static final Pattern TAG = Pattern.compile("<(/?)([A-Za-z_][\\w.-]{0,40})(\\s[^<>]*?)?(/?)>");
    private static final Pattern MACHINE_SUBJECT = Pattern.compile("CN=\\d{1,4};\\d{1,4};\\d{1,4};[\\d.]{1,12}\\.local");

    static String hidden(String value) {
        return "(hidden, " + value.codePointCount(0, value.length()) + " characters)";
    }

    /** The name in a certificate, when it has the form that only holds the model and the firmware. */
    static String subject(String subject) {
        return MACHINE_SUBJECT.matcher(subject.replace("\\;", ";")).matches() ? subject : hidden(subject);
    }

    /** The status line and the headers, one to a line. */
    static String head(String head) {
        StringBuilder safe = new StringBuilder();
        head.lines().forEach(line -> {
            int colon = line.indexOf(':');
            if (safe.isEmpty()) {
                safe.append(line);
            } else if (colon > 0 && HEADERS.contains(line.substring(0, colon).strip().toLowerCase(Locale.ROOT))) {
                safe.append(line);
            } else if (colon > 0) {
                safe.append(line, 0, colon + 1).append(' ').append(hidden(line.substring(colon + 1).strip()));
            } else {
                safe.append(hidden(line));
            }
            safe.append('\n');
        });
        return safe.toString();
    }

    /** Empty when the body is neither JSON nor made of tags, so that nothing in it can be told apart. */
    static Optional<String> body(byte[] body) {
        if (body.length == 0) {
            return Optional.of("");
        }
        String text = new String(body, StandardCharsets.UTF_8);
        String start = text.stripLeading();
        if (start.startsWith("{") || start.startsWith("[")) {
            return json(body);
        }
        return start.startsWith("<") ? Optional.of(tags(text)) : Optional.empty();
    }

    private static Optional<String> json(byte[] body) {
        try {
            JsonNode json = JsonMapper.shared().readTree(body);
            if (!(json instanceof ObjectNode object)) {
                return Optional.of(hidden(json.toString()));
            }
            ObjectNode safe = JsonMapper.shared().createObjectNode();
            object.properties().forEach(field -> {
                String name = field.getKey();
                JsonNode value = field.getValue();
                if (FIELDS.contains(name) && value.isValueNode() && value.asString().length() <= 40) {
                    safe.set(name, value);
                } else if (GROUPS.contains(name)) {
                    safe.set(name, numbersOnly(value));
                } else {
                    safe.put(name, hidden(value.isString() ? value.asString() : value.toString()));
                }
            });
            return Optional.of(safe.toString());
        } catch (JacksonException e) {
            return Optional.empty();
        }
    }

    private static JsonNode numbersOnly(JsonNode node) {
        if (node instanceof ObjectNode object) {
            ObjectNode safe = JsonMapper.shared().createObjectNode();
            object.properties().forEach(field -> safe.set(field.getKey(), numbersOnly(field.getValue())));
            return safe;
        }
        if (node instanceof ArrayNode array) {
            ArrayNode safe = JsonMapper.shared().createArrayNode();
            array.forEach(item -> safe.add(numbersOnly(item)));
            return safe;
        }
        if (node.isNumber() || node.isBoolean() || node.isNull()) {
            return node;
        }
        return JsonMapper.shared().getNodeFactory().stringNode(hidden(node.asString()));
    }

    /** Keeps the names of the tags and drops their attributes. */
    private static String tags(String text) {
        StringBuilder safe = new StringBuilder();
        String open = "";
        Matcher piece = PIECE.matcher(text);
        while (piece.find()) {
            String part = piece.group();
            Matcher tag = TAG.matcher(part);
            if (tag.matches()) {
                open = tag.group(1).isEmpty() && tag.group(4).isEmpty() ? tag.group(2) : "";
                safe.append('<').append(tag.group(1)).append(tag.group(2)).append(tag.group(4)).append('>');
            } else if (part.isBlank()) {
                safe.append(part);
            } else {
                safe.append(harmless(open, part.strip()) ? part : hidden(part));
            }
        }
        return safe.toString();
    }

    private static boolean harmless(String tag, String value) {
        return switch (tag) {
            case "error_code", "session_id", "upload_size", "upload_freesize" -> NUMBER.matcher(value).matches();
            case "file_name" -> DESIGN_NAME.matcher(value).matches();
            case "upload_path" -> UPLOAD_PATH.matcher(value).matches();
            default -> false;
        };
    }
}
