// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.engine.rules;

import io.github.cbartram.stitchwren.engine.machine.MachineProfile;
import io.github.cbartram.stitchwren.engine.validate.Finding;
import io.github.cbartram.stitchwren.engine.validate.Severity;
import java.text.Normalizer;
import java.util.Collection;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * File names, without their extension, that the machine shows correctly and every computer can create. The machine
 * profile decides which characters are allowed.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class SafeNames {
    private static final String FALLBACK = "design";
    /** Windows treats these as devices, with any extension. */
    private static final Pattern DEVICE = Pattern.compile("(?i)CON|PRN|AUX|NUL|COM[0-9]|LPT[0-9]");
    /** Letters that don't come apart into a plain letter and an accent. */
    private static final Map<Integer, String> PLAIN = Map.ofEntries(
            Map.entry((int) 'ß', "ss"), Map.entry((int) 'æ', "ae"), Map.entry((int) 'Æ', "AE"),
            Map.entry((int) 'œ', "oe"), Map.entry((int) 'Œ', "OE"), Map.entry((int) 'ø', "o"),
            Map.entry((int) 'Ø', "O"), Map.entry((int) 'đ', "d"), Map.entry((int) 'Đ', "D"),
            Map.entry((int) 'ł', "l"), Map.entry((int) 'Ł', "L"), Map.entry((int) 'þ', "th"),
            Map.entry((int) 'Þ', "TH"));

    /**
     * The finding for a name that needs another one. Its message suggests one. Which names are taken is only known
     * where the file is written, so the message says that a number may be added.
     */
    public static Optional<Finding> check(String name, MachineProfile machine) {
        if (isSafe(name, machine.safeFileName())) {
            return Optional.empty();
        }
        String message = "The machine or the drive may not handle the name \"" + name + "\". A safe name would be \""
                + clean(name, machine, Set.of()) + "\", with a number added if that name is taken.";
        return Optional.of(new Finding(Severity.FIXED, "UNSAFE_NAME", message));
    }

    /**
     * A safe name close to the given one. A name that is already safe and free stays as it is.
     *
     * @param taken names in use, without their extensions. Upper and lower case count as the same name
     */
    public static String clean(String name, MachineProfile machine, Collection<String> taken) {
        Pattern safe = machine.safeFileName();
        String base = isSafe(name, safe) ? name : replace(name, safe);
        Set<String> used = taken.stream().map(SafeNames::fold).collect(Collectors.toSet());
        String separator = safe.matcher("_").matches() ? "_" : "";
        String candidate = base;
        for (int number = 2; used.contains(fold(candidate)) || DEVICE.matcher(candidate).matches(); number++) {
            String suffix = separator + number;
            candidate = base.substring(0, Math.min(base.length(), StartingValues.LONGEST_NAME - suffix.length()))
                    + suffix;
        }
        return candidate;
    }

    private static boolean isSafe(String name, Pattern safe) {
        return name.length() <= StartingValues.LONGEST_NAME && safe.matcher(name).matches()
                && !DEVICE.matcher(name).matches();
    }

    private static String replace(String name, Pattern safe) {
        StringBuilder result = new StringBuilder();
        boolean gap = false;
        String apart = Normalizer.normalize(name, Normalizer.Form.NFKD).replaceAll("\\p{M}+", "");
        for (int character : apart.codePoints().toArray()) {
            String plain = PLAIN.getOrDefault(character, Character.toString(character));
            if (safe.matcher(plain).matches()) {
                if (gap && !result.isEmpty() && !result.toString().endsWith("_") && !plain.equals("_")
                        && safe.matcher("_").matches()) {
                    result.append('_');
                }
                result.append(plain);
                gap = false;
            } else {
                gap = true;
            }
        }
        result.setLength(Math.min(result.length(), StartingValues.LONGEST_NAME));
        if (result.codePoints().noneMatch(Character::isLetterOrDigit)) {
            return FALLBACK;
        }
        if (DEVICE.matcher(result).matches()) {
            result.append(safe.matcher("_").matches() ? "_" : FALLBACK);
        }
        while (!result.isEmpty() && !safe.matcher(result).matches()) {
            result.setLength(result.length() - 1);
        }
        return result.isEmpty() ? FALLBACK : result.toString();
    }

    private static String fold(String name) {
        return name.toUpperCase(Locale.ROOT).toLowerCase(Locale.ROOT);
    }
}
