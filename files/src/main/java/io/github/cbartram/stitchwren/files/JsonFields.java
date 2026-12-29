// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.files;

import io.github.cbartram.stitchwren.formats.DesignFormatException;
import java.util.HashSet;
import java.util.Set;
import tools.jackson.databind.JsonNode;

/**
 * One object of {@code document.json}. Every value has to have the right type, and {@link #finish} refuses a field
 * that nothing asked for, so that nothing of a project is dropped without a word.
 */
final class JsonFields {
    private final JsonNode node;
    private final Set<String> asked = new HashSet<>();

    JsonFields(JsonNode node) throws DesignFormatException {
        if (node == null || !node.isObject()) {
            throw damaged();
        }
        this.node = node;
    }

    /** The value of a field, or null when there is none. */
    JsonNode optional(String name) {
        asked.add(name);
        return node.get(name);
    }

    JsonNode required(String name) throws DesignFormatException {
        JsonNode value = optional(name);
        if (value == null) {
            throw damaged();
        }
        return value;
    }

    String text(String name, int longest) throws DesignFormatException {
        return text(required(name), longest);
    }

    static String text(JsonNode value, int longest) throws DesignFormatException {
        if (!value.isString() || value.stringValue().length() > longest) {
            throw damaged();
        }
        return value.stringValue();
    }

    long whole(String name, long least, long most) throws DesignFormatException {
        JsonNode value = required(name);
        if (!value.isIntegralNumber() || !value.canConvertToLong()
                || value.longValue() < least || value.longValue() > most) {
            throw damaged();
        }
        return value.longValue();
    }

    double number(String name, double least, double most) throws DesignFormatException {
        JsonNode value = required(name);
        if (!value.isNumber()) {
            throw damaged();
        }
        double number = value.doubleValue();
        // Asked this way round, so that a value that is no number is refused too.
        if (!(number >= least && number <= most)) {
            throw damaged();
        }
        return number;
    }

    boolean flag(String name) throws DesignFormatException {
        JsonNode value = required(name);
        if (!value.isBoolean()) {
            throw damaged();
        }
        return value.booleanValue();
    }

    /** A field that may be left out, and then means what is given here. */
    boolean flag(String name, boolean without) throws DesignFormatException {
        return optional(name) == null ? without : flag(name);
    }

    void finish() throws DesignFormatException {
        for (String name : node.propertyNames()) {
            if (!asked.contains(name)) {
                throw ProjectZip.broken("The project holds something that this version of Stitchwren doesn't know ("
                        + shortened(name) + "). It was left as it is. A newer Stitchwren may open it.");
            }
        }
    }

    static String shortened(String name) {
        return name.length() <= 40 ? name : name.substring(0, 40) + "…";
    }

    static DesignFormatException damaged() {
        return ProjectZip.broken("The description of the project is damaged.");
    }
}
