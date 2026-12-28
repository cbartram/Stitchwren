// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.cbartram.stitchwren.wifi.Certificate;
import io.github.cbartram.stitchwren.wifi.Failure;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class FailureTextTest {
    @Test
    void noTechnicalWordReachesThePerson() {
        String technical = "java.net.SocketException: HTTP 500 to /info, certificate. Keep what --verbose printed";
        List<Failure> all = List.of(new Failure.AddressRefused(technical), new Failure.NotReached(technical),
                new Failure.NotABrotherMachine(technical), new Failure.BadAnswer(technical),
                new Failure.CertificateChanged(
                        new Certificate("aa", "CN=x", Certificate.Seen.CHANGED, Optional.of("bb"))),
                new Failure.NoRoom(2, 1), new Failure.TooLarge(2, 1),
                new Failure.FieldTooSmall(120, 90, OptionalDouble.of(100), OptionalDouble.of(100)),
                new Failure.Refused(technical), new Failure.DesignHasErrors(List.of()),
                new Failure.EncryptionUnavailable(), new Failure.MemoryUnusable(technical));

        for (Failure failure : all) {
            String text = FailureText.of(failure, LengthUnit.MILLIMETERS);

            for (String word : List.of("HTTP", "/info", "certificate", "Exception", "java", "--")) {
                assertFalse(text.contains(word), text);
            }
        }
        for (Failure failure : all) {
            String text = FailureText.ofSend(failure, LengthUnit.MILLIMETERS);

            for (String word : List.of("HTTP", "/info", "certificate", "Exception", "java", "--")) {
                assertFalse(text.contains(word), text);
            }
            assertTrue(Stream.of("Find my machine", "try again", "Try again", "USB drive", "Shrink", "Checks",
                    "open it again", "pick it again").anyMatch(text::contains), text);
        }
        // Every kind is in the list.
        assertEquals(Set.of(Failure.class.getPermittedSubclasses()),
                all.stream().map(Failure::getClass).collect(Collectors.toSet()));
    }
}
