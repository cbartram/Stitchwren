// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.validate;

import java.util.Optional;

/**
 * One problem with a design.
 *
 * @param code    a stable name for the rule, such as OUTSIDE_FIELD
 * @param message what will happen, in plain language
 * @param fix     how to change the plan so that the problem goes away, when there is a safe way
 */
public record Finding(Severity severity, String code, String message, Optional<Fix> fix) {
    public Finding(Severity severity, String code, String message) {
        this(severity, code, message, Optional.empty());
    }
}
