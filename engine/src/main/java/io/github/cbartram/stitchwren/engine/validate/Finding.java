// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.validate;

/**
 * One problem with a design.
 *
 * @param code    a stable name for the rule, such as OUTSIDE_FIELD
 * @param message what will happen, in plain language
 */
public record Finding(Severity severity, String code, String message) {
}
