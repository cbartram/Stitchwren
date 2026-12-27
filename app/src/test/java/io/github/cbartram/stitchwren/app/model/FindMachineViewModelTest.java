// SPDX-License-Identifier: GPL-3.0-only
package io.github.cbartram.stitchwren.app.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.cbartram.stitchwren.app.settings.SettingsStore;
import io.github.cbartram.stitchwren.engine.machine.MachineProfiles;
import io.github.cbartram.stitchwren.wifi.Certificate;
import io.github.cbartram.stitchwren.wifi.Failure;
import io.github.cbartram.stitchwren.wifi.Reply;
import io.github.cbartram.stitchwren.wifi.search.Finder;
import io.github.cbartram.stitchwren.wifi.search.FoundMachine;
import io.github.cbartram.stitchwren.wifi.search.SearchOutcome;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Queue;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FindMachineViewModelTest {
    private static final String PRINT = "a".repeat(64);

    @TempDir
    Path folder;

    private final Queue<Runnable> background = new ArrayDeque<>();
    private final Queue<Runnable> window = new ArrayDeque<>();
    private SearchOutcome outcome = searched();
    private Reply<FoundMachine> reply;
    private int searches;
    private final List<Consumer<FoundMachine>> told = new ArrayList<>();
    /** What happens while a search runs, instead of the machines of the outcome. */
    private Consumer<Consumer<FoundMachine>> during;

    private final Finder finder = new Finder() {
        @Override
        public SearchOutcome search(Consumer<Double> progress, Consumer<FoundMachine> found) {
            searches++;
            told.add(found);
            if (during != null) {
                during.accept(found);
            } else {
                outcome.machines().forEach(found);
            }
            progress.accept(1.0);
            return outcome;
        }

        @Override
        public Reply<FoundMachine> ask(String address) {
            return reply;
        }
    };

    private RememberedMachines memory() {
        return new RememberedMachines(new SettingsStore(Optional.of(folder)));
    }

    private FindMachineViewModel model(boolean mac) throws IOException {
        return new FindMachineViewModel(new MachineViewModel(MachineProfiles.load(MachineProfiles.DEFAULT_ID)),
                memory(), finder, background::add, window::add, mac);
    }

    private void runAll() {
        while (!background.isEmpty() || !window.isEmpty()) {
            (background.isEmpty() ? window : background).remove().run();
        }
    }

    private static SearchOutcome searched(FoundMachine... machines) {
        return new SearchOutcome(SearchOutcome.Verdict.SEARCHED, Arrays.asList(machines), 0, false);
    }

    private static FoundMachine machine(String address, String serial) {
        return machine(address, serial, PRINT, 100);
    }

    private static FoundMachine machine(String address, String serial, String print, double field) {
        return new FoundMachine(address, serial, "Sewing room", "56", print, OptionalDouble.of(field),
                OptionalDouble.of(field));
    }

    private static List<String> addresses(FindMachineViewModel model) {
        return model.found().stream().map(row -> row.machine().address()).toList();
    }

    @Test
    void nothingIsSearchedUntilAsked() throws IOException {
        FindMachineViewModel model = model(false);
        runAll();

        assertEquals(0, searches);
        assertFalse(model.busyProperty().get());
    }

    @Test
    void listsTwoMachinesThatCanBeToldApartAndRemembersThePickedOne() throws IOException {
        outcome = searched(machine("192.168.1.150", "AAAA1111"), machine("192.168.1.9", "BBBB2222"));
        FindMachineViewModel model = model(false);

        model.search();
        assertTrue(model.busyProperty().get());
        runAll();

        assertEquals("Found 2 machines.", model.statusProperty().get());
        assertEquals(List.of("192.168.1.9", "192.168.1.150"), addresses(model));
        assertTrue(model.found().getFirst().detail().contains("address 192.168.1.9"));
        assertTrue(model.found().getFirst().detail().endsWith("ending in 2222"));
        assertNull(memory().machine());

        model.pick(model.found().getLast());

        assertEquals("AAAA1111", memory().machine().serial());
        assertEquals("192.168.1.150", memory().machine().address());
        assertTrue(model.found().getLast().title().endsWith("(your machine)"));
        model.forget();
        assertNull(memory().machine());
    }

    @Test
    void aMachineThatMovedIsFoundAgainAndTheNewComerAtItsAddressIsNotTakenForIt() throws IOException {
        FindMachineViewModel model = model(false);
        outcome = searched(machine("192.168.1.50", "AAAA1111"));
        model.search();
        runAll();
        model.pick(model.found().getFirst());

        outcome = searched(machine("192.168.1.50", "CCCC3333"), machine("192.168.1.77", "AAAA1111"));
        model.search();
        runAll();

        assertEquals("192.168.1.77", memory().machine().address());
        assertTrue(model.adviceProperty().get().contains("new address"));

        outcome = searched(machine("192.168.1.77", "CCCC3333"));
        model.search();
        runAll();

        assertEquals("192.168.1.77", memory().machine().address());
        assertEquals("AAAA1111", memory().machine().serial());
    }

    @Test
    void anotherCertificateIsOnlyTakenWhenThePersonPicksIt() throws IOException {
        FindMachineViewModel model = model(false);
        outcome = searched(machine("192.168.1.50", "AAAA1111"));
        model.search();
        runAll();
        model.pick(model.found().getFirst());

        outcome = searched(machine("192.168.1.60", "AAAA1111", "b".repeat(64), 100));
        model.search();
        runAll();

        assertEquals("192.168.1.50", memory().machine().address());
        assertEquals(PRINT, memory().machine().fingerprint());
        assertTrue(model.found().getFirst().warning().contains("doesn't identify itself the way it did before"));
        model.pick(model.found().getFirst());
        assertEquals("b".repeat(64), memory().machine().fingerprint());
    }

    private FindMachineViewModel remembering(String address, String serial) throws IOException {
        FindMachineViewModel model = model(false);
        outcome = searched(machine(address, serial));
        model.search();
        runAll();
        model.pick(model.found().getFirst());
        return model;
    }

    private void runWindow() {
        while (!window.isEmpty()) {
            window.remove().run();
        }
    }

    @Test
    void theNewAddressIsKeptAsSoonAsTheMachineHasProvenItself() throws IOException {
        FindMachineViewModel model = remembering("192.168.1.50", "AAAA1111");
        during = found -> {
            found.accept(machine("192.168.1.77", "AAAA1111"));
            runWindow();
            model.cancel();
        };

        model.search();
        runAll();

        assertEquals("192.168.1.77", memory().machine().address());
    }

    @Test
    void aSerialNumberThatShowsUpTwiceMovesNothing() throws IOException {
        FindMachineViewModel model = remembering("192.168.1.50", "AAAA1111");
        outcome = searched(machine("192.168.1.77", "AAAA1111"), machine("192.168.1.88", "AAAA1111"));

        model.search();
        runAll();

        assertEquals("192.168.1.50", memory().machine().address());
        assertFalse(model.adviceProperty().get().contains("new address"));

        // The second one may show another certificate, and it may answer after the first was taken over.
        outcome = searched(machine("192.168.1.77", "AAAA1111"),
                machine("192.168.1.88", "AAAA1111", "b".repeat(64), 100));
        model.search();
        runAll();

        assertEquals("192.168.1.50", memory().machine().address());
        assertTrue(model.adviceProperty().get().startsWith("Two devices"));
    }

    @Test
    void aMachineThatWasForgottenDuringASearchStaysForgotten() throws IOException {
        FindMachineViewModel model = remembering("192.168.1.50", "AAAA1111");
        during = found -> {
            model.forget();
            found.accept(machine("192.168.1.77", "AAAA1111"));
        };

        model.search();
        runAll();

        assertNull(memory().machine());
    }

    @Test
    void aLateAnswerOfACancelledSearchDoesntShowUpInTheNext() throws IOException {
        FindMachineViewModel model = model(false);
        model.search();
        background.remove().run();
        model.cancel();
        model.search();

        told.getFirst().accept(machine("192.168.1.99", "OLD00000"));
        outcome = searched(machine("192.168.1.50", "AAAA1111"));
        runAll();

        assertEquals(List.of("192.168.1.50"), addresses(model));
    }

    @Test
    void offersToTypeTheAddressWhenNotEverythingWasSearched() throws IOException {
        FindMachineViewModel model = model(false);
        for (SearchOutcome partial : List.of(
                new SearchOutcome(SearchOutcome.Verdict.SEARCHED, List.of(machine("192.168.1.5", "S1")), 0, true),
                new SearchOutcome(SearchOutcome.Verdict.SEARCHED, List.of(), 0, true),
                new SearchOutcome(SearchOutcome.Verdict.SEARCHED, List.of(), 2, false))) {
            outcome = partial;
            model.search();
            runAll();

            String advice = model.adviceProperty().get();
            String start = partial.stoppedEarly() ? "The search took too long" : "This computer has many";
            assertTrue(advice.startsWith(start), advice);
            assertTrue(advice.lines().findFirst().orElseThrow().contains("type its address"), advice);
        }
    }

    @Test
    void aBlockedNetworkMayAlsoBeAVpnOrASecurityProgram() throws IOException {
        FindMachineViewModel model = model(true);
        outcome = new SearchOutcome(SearchOutcome.Verdict.BLOCKED, List.of(), 0, false);
        model.search();
        runAll();

        String advice = model.adviceProperty().get();
        assertTrue(advice.indexOf("VPN") > advice.indexOf("Local Network"), advice);
        assertTrue(advice.contains("security program"), advice);
    }

    @Test
    void saysThatYoursIsntAmongTheMachinesThatWereFound() throws IOException {
        FindMachineViewModel model = remembering("192.168.1.50", "AAAA1111");
        outcome = searched(machine("192.168.1.60", "CCCC3333"));

        model.search();
        runAll();

        assertTrue(model.adviceProperty().get().contains("Your machine wasn't among them."));
    }

    @Test
    void aMachineThatAnotherCopyOfTheAppForgotIsNotWrittenBack() throws IOException {
        FindMachineViewModel model = remembering("192.168.1.50", "AAAA1111");
        memory().forget();
        outcome = searched(machine("192.168.1.77", "AAAA1111"));

        model.search();
        runAll();

        assertNull(memory().machine());
        assertFalse(model.adviceProperty().get().contains("new address"));
        assertEquals("", model.rememberedTitle());
    }

    @Test
    void saysAtTheTopWhenTheChoiceCantBeSaved() throws IOException {
        Path file = Files.writeString(folder.resolve("not-a-folder"), "");
        var model = new FindMachineViewModel(new MachineViewModel(MachineProfiles.load(MachineProfiles.DEFAULT_ID)),
                new RememberedMachines(new SettingsStore(Optional.of(file))), finder, background::add, window::add,
                false);
        outcome = searched(machine("192.168.1.50", "AAAA1111"));
        model.search();
        runAll();

        model.pick(model.found().getFirst());

        assertTrue(model.statusProperty().get().contains("couldn't be saved"));
    }

    @Test
    void aNameFromTheSettingsFileIsCleaned() throws IOException {
        Files.writeString(folder.resolve("machine.properties"), "address=192.168.1.5\ncertificate=" + PRINT
                + "\nname=Sew\\ning\\u202Eroom");

        assertEquals("Sew?ing?room", memory().machine().name());
    }

    @Test
    void saysSoWhenTheSewingFieldDiffers() throws IOException {
        outcome = searched(machine("192.168.1.50", "AAAA1111", PRINT, 130));
        FindMachineViewModel model = model(false);
        model.search();
        runAll();

        assertTrue(model.found().getFirst().warning().contains("130.0 × 130.0 mm"));
        model.pick(model.found().getFirst());
        assertTrue(model.rememberedWarning().contains("100.0 × 100.0 mm"));
    }

    @Test
    void explainsWhatToCheckWhenNothingIsFound() throws IOException {
        FindMachineViewModel model = model(true);
        model.search();
        runAll();

        assertEquals("No machine was found.", model.statusProperty().get());
        assertTrue(model.adviceProperty().get().contains("2.4 GHz"));
        assertTrue(model.adviceProperty().get().contains("Local Network"));
    }

    @Test
    void saysWhenThereIsNoNetworkOrNoPermission() throws IOException {
        FindMachineViewModel model = model(true);
        outcome = new SearchOutcome(SearchOutcome.Verdict.NO_NETWORK, List.of(), 0, false);
        model.search();
        runAll();
        assertTrue(model.statusProperty().get().contains("isn't connected"));

        outcome = new SearchOutcome(SearchOutcome.Verdict.BLOCKED, List.of(), 0, false);
        model.search();
        runAll();
        assertTrue(model.statusProperty().get().startsWith("Your Mac didn't let"));
        assertTrue(model.adviceProperty().get().contains("System Settings"));
        assertFalse(model.busyProperty().get());
    }

    @Test
    void whatArrivesAfterCancelOrCloseChangesNothing() throws IOException {
        outcome = searched(machine("192.168.1.50", "AAAA1111"));
        FindMachineViewModel model = model(false);
        model.search();
        background.remove().run();

        model.cancel();
        runAll();

        assertEquals("Stopped.", model.statusProperty().get());
        assertEquals(List.of(), addresses(model));
        assertFalse(model.busyProperty().get());

        model.search();
        model.close();
        runAll();
        assertEquals(1, searches);
    }

    @Test
    void asksATypedAddressAndShowsWhyItFailed() throws IOException {
        FindMachineViewModel model = model(false);
        reply = new Reply.Failed<>(new Failure.NotReached("Can't reach 192.168.1.9: No route to host."));
        model.ask("192.168.1.9");
        runAll();
        assertEquals("Nothing answered at that address.", model.statusProperty().get());

        reply = new Reply.Failed<>(new Failure.NotABrotherMachine("it answers HTTP 404 to /info."));
        model.ask("192.168.1.9");
        runAll();
        assertTrue(model.statusProperty().get().contains("Brother machine"));
        assertFalse(model.statusProperty().get().contains("HTTP"));

        reply = new Reply.Answered<>(machine("192.168.1.9", "AAAA1111"),
                new Certificate(PRINT, "CN=fake", Certificate.Seen.FIRST_TIME, Optional.empty()));
        model.ask("192.168.1.9");
        runAll();
        assertEquals(List.of("192.168.1.9"), addresses(model));
    }

    @Test
    void anAddressOfTheSettingsFileIsBroughtIntoOneForm() throws IOException {
        Files.writeString(folder.resolve("machine.properties"),
                "address=192.168.001.060\ncertificate=" + PRINT);

        assertEquals("192.168.1.60", memory().machine().address());
    }

    @Test
    void aDamagedOrEditedSettingsFileGivesNoMachine() throws IOException {
        for (String text : List.of("address=8.8.8.8\ncertificate=" + PRINT, "address=example.com\ncertificate=" + PRINT,
                "address=192.168.1.5\ncertificate=zz", "address=192.168.1.5", "\\uZZZZ", "\u0000\u0001")) {
            Files.writeString(folder.resolve("machine.properties"), text);

            assertNull(memory().machine(), text);
        }
    }
}
