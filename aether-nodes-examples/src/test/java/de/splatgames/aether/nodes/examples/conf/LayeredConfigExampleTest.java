/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.aether.nodes.examples.conf;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.config.ConfigPath;
import de.splatgames.aether.nodes.kit.config.ConfigProvenance;
import de.splatgames.aether.nodes.kit.config.ConfigResolution;
import de.splatgames.aether.nodes.kit.config.Definition;
import de.splatgames.aether.nodes.kit.config.LayeredConfig;
import de.splatgames.aether.nodes.kit.config.ResolvedEntry;
import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import de.splatgames.aether.nodes.kit.config.value.ListValue;
import de.splatgames.aether.nodes.kit.config.value.StringValue;
import de.splatgames.aether.nodes.kit.config.value.UnknownValue;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.testkit.Golden;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies direct line reading, configuration layering, deferred values, clears and provenance.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LayeredConfigExampleTest {

    /**
     * Lower-precedence sample source read from the committed {@code conf-layered} fixture.
     */
    @NotNull
    private static final String SYSTEM_TEXT = readFixture("system.conf");

    /**
     * Higher-precedence sample source read from the committed {@code conf-layered} fixture.
     */
    @NotNull
    private static final String USER_TEXT = readFixture("user.conf");

    @Test
    @DisplayName("user values override system values, aliases accumulate and empty values clear")
    void resolvesLayers() {
        final LayeredRun run = resolve(SYSTEM_TEXT, USER_TEXT);
        final List<ResolvedEntry> entries = run.resolution().config().entries();
        final Definition cleared = run.resolution().config().clearedBy(ConfigPath.of("server", "motd"));

        assertAll(
                () -> assertEquals(ConfigResolution.Completion.COMPLETE, run.resolution().completion()),
                () -> assertEquals(List.of("server.url", "server.host", "server.port", "server.alias"),
                        entries.stream().map(entry -> entry.path().toString()).toList()),
                () -> assertEquals(StringValue.of("http://example.org:9090"), entries.get(0).value()),
                () -> assertEquals(ConfigProvenance.Kind.SINGLE, entries.get(0).provenance().kind()),
                () -> assertEquals(StringValue.of("example.org"), entries.get(1).value()),
                () -> assertEquals(IntegerValue.of(9090), entries.get(2).value()),
                () -> assertEquals(ConfigProvenance.Kind.OVERRIDDEN, entries.get(2).provenance().kind()),
                () -> assertInstanceOf(ListValue.class, entries.get(3).value()),
                () -> assertEquals(2, ((ListValue) entries.get(3).value()).elements().size()),
                () -> assertNull(run.resolution().config().find(ConfigPath.of("server", "motd"))),
                () -> assertNotNull(cleared),
                () -> assertEquals(LayeredConfigExample.USER, Objects.requireNonNull(cleared).layer()));
    }

    @Test
    @DisplayName("provenance descriptions identify winners, overridden values and contributors")
    void explainsProvenance() {
        final LayeredRun run = resolve(SYSTEM_TEXT, USER_TEXT);
        final List<String> portLines = LayeredConfigExample.explain(
                run.resolution(), run.sources(), ConfigPath.of("server", "port"));
        final List<String> aliasLines = LayeredConfigExample.explain(
                run.resolution(), run.sources(), ConfigPath.of("server", "alias"));
        final String port = String.join("\n", portLines) + "\n";
        final String alias = String.join("\n", aliasLines) + "\n";

        Golden.assertMatches(Path.of("src/test/resources/examples/conf-layered/explain-port.txt"), port);
        Golden.assertMatches(Path.of("src/test/resources/examples/conf-layered/explain-alias.txt"), alias);
        assertAll(
                () -> assertEquals(List.of(
                                "set at user.conf:3:1 (layer user, priority NORMAL(0))",
                                "overrides at system.conf:4:1 (layer system, priority NORMAL(0))"), portLines),
                () -> assertEquals(List.of(
                                "accumulated from 2 definitions",
                                "  set at system.conf:5:1 (layer system, priority NORMAL(0))",
                                "  set at user.conf:4:1 (layer user, priority NORMAL(0))"), aliasLines),
                () -> assertTrue(port.endsWith("\n")),
                () -> assertTrue(alias.endsWith("\n")),
                () -> assertEquals(List.of(
                                "set (layer system, priority DEFAULT): derived from server.host and server.port"),
                        LayeredConfigExample.explain(
                                run.resolution(), run.sources(), ConfigPath.of("server", "url"))),
                () -> assertEquals(List.of(
                                "set at system.conf:3:1 (layer system, priority NORMAL(0))"),
                        LayeredConfigExample.explain(
                                run.resolution(), run.sources(), ConfigPath.of("server", "host"))),
                () -> assertEquals(List.of(), LayeredConfigExample.explain(
                        run.resolution(), run.sources(), ConfigPath.of("server", "motd"))));
    }

    @Test
    @DisplayName("line and section problems are reported exactly once")
    void reportsLineProblemsOnce() {
        final LayeredRun run = resolve(SYSTEM_TEXT, USER_TEXT);
        final List<String> codes = run.diagnostics().all().stream()
                .map(diagnostic -> Objects.requireNonNull(diagnostic.code()).id())
                .toList();

        assertEquals(List.of("AN1009", "CF0001"), codes);
    }

    @Test
    @DisplayName("entries after nameless sections remain outside a configuration section")
    void namelessSectionsLeaveEntriesOutsideSections() {
        final LayeredRun run = assertDoesNotThrow(() -> resolve(
                "[ ]\nhost = system\n", "[]\nhost = user\n"));
        final List<String> codes = run.diagnostics().all().stream()
                .map(diagnostic -> Objects.requireNonNull(diagnostic.code()).id())
                .toList();

        assertAll(
                () -> assertEquals(List.of("AN1007", "CF0001", "AN1007", "CF0001"), codes),
                () -> assertNull(run.resolution().config().find(ConfigPath.of("server", "host"))));
    }

    @Test
    @DisplayName("continuations join values and unavailable dependencies poison the derived value")
    void joinsContinuationsAndPoisonsTheDerivedValue() {
        final LayeredRun run = resolve(
                "[server]\nmotd = Welcome \\\n  to the server\nport = eighty\n",
                "");
        final UnknownValue url = assertInstanceOf(
                UnknownValue.class,
                Objects.requireNonNull(run.resolution().config().find(ConfigPath.of("server", "url"))).value());

        assertAll(
                () -> assertEquals("Welcome   to the server",
                        ((StringValue) Objects.requireNonNull(run.resolution().config()
                                .find(ConfigPath.of("server", "motd"))).value()).value()),
                () -> assertEquals("server.host or server.port is not available", url.reason()),
                () -> assertTrue(run.diagnostics().isEmpty()));
    }

    @Test
    @DisplayName("line reading reports incomplete cancellation only after its bounded polling interval")
    void readReportsCompleteness() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit small = sources.addRoot(SourceText.of("small.conf", SYSTEM_TEXT));
        final SourceUnit large = sources.addRoot(SourceText.of(
                "large.conf", "[server]\n" + "k = v\n".repeat(2_000)));
        final Diagnostics firstDiagnostics = Diagnostics.create();
        final LayeredConfig.Builder first = LayeredConfig.builder();
        final boolean complete = LayeredConfigExample.read(
                small, LayeredConfigExample.SYSTEM, first, firstDiagnostics, Cancellation.NONE);
        firstDiagnostics.finish();
        final Diagnostics secondDiagnostics = Diagnostics.create();
        final LayeredConfig.Builder second = LayeredConfig.builder();
        final boolean cancelled;
        try (CancellationSource source = CancellationSource.create()) {
            source.cancel();
            cancelled = LayeredConfigExample.read(
                    large, LayeredConfigExample.SYSTEM, second, secondDiagnostics, source.token());
        }
        secondDiagnostics.finish();

        assertAll(
                () -> assertTrue(complete),
                () -> assertEquals(4, first.build().definitions().size()),
                () -> assertEquals(false, cancelled),
                () -> assertTrue(second.build().definitions().size() < 2_000));
    }

    @Test
    @DisplayName("resolution rejects a partially read source instead of using its accepted prefix")
    void resolveRejectsPartialReads() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit system = sources.addRoot(SourceText.of(
                "system.conf", "[server]\n" + "k = v\n".repeat(2_000)));
        final SourceUnit user = sources.addRoot(SourceText.of("user.conf", ""));
        final Diagnostics diagnostics = Diagnostics.create();

        try (CancellationSource source = CancellationSource.create()) {
            source.cancel();
            assertThrows(CancelledException.class, () -> LayeredConfigExample.resolve(
                    system, user, diagnostics, source.token()));
        }
        diagnostics.finish();
    }

    @Test
    @DisplayName("an explicit URL wins without forcing unavailable derived dependencies")
    void explicitUrlWinsWithoutDerivedDependencies() {
        final LayeredRun run = resolve("[server]\nurl = https://example.org\n", "");
        final ResolvedEntry entry = run.resolution().config().find(ConfigPath.of("server", "url"));

        assertAll(
                () -> assertEquals(StringValue.of("https://example.org"), Objects.requireNonNull(entry).value()),
                () -> assertTrue(run.diagnostics().isEmpty()));
    }

    @Test
    @DisplayName("cancellation first observed by resolution is represented by its completion")
    void resolutionReportsCancellationAfterCompleteSmallReads() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit system = sources.addRoot(SourceText.of("system.conf", "[server]\nhost = a\n"));
        final SourceUnit user = sources.addRoot(SourceText.of("user.conf", ""));
        final Diagnostics diagnostics = Diagnostics.create();
        final ConfigResolution resolution;
        try (CancellationSource source = CancellationSource.create()) {
            source.cancel();
            resolution = LayeredConfigExample.resolve(system, user, diagnostics, source.token());
        }
        diagnostics.finish();

        assertEquals(ConfigResolution.Completion.CANCELLED, resolution.completion());
    }

    @Test
    @DisplayName("layered entry points reject null arguments")
    void rejectsNulls() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit system = sources.addRoot(SourceText.of("system.conf", ""));
        final SourceUnit user = sources.addRoot(SourceText.of("user.conf", ""));
        final Diagnostics diagnostics = Diagnostics.create();
        final LayeredConfig.Builder config = LayeredConfig.builder();
        final ConfigResolution resolution = resolve("", "").resolution();
        final ConfigPath path = ConfigPath.of("server", "host");

        assertAll(
                () -> assertThrows(NullPointerException.class, () -> LayeredConfigExample.read(
                        null, LayeredConfigExample.SYSTEM, config, diagnostics, Cancellation.NONE)),
                () -> assertThrows(NullPointerException.class, () -> LayeredConfigExample.read(
                        system, null, config, diagnostics, Cancellation.NONE)),
                () -> assertThrows(NullPointerException.class, () -> LayeredConfigExample.read(
                        system, LayeredConfigExample.SYSTEM, null, diagnostics, Cancellation.NONE)),
                () -> assertThrows(NullPointerException.class, () -> LayeredConfigExample.read(
                        system, LayeredConfigExample.SYSTEM, config, null, Cancellation.NONE)),
                () -> assertThrows(NullPointerException.class, () -> LayeredConfigExample.read(
                        system, LayeredConfigExample.SYSTEM, config, diagnostics, null)),
                () -> assertThrows(NullPointerException.class, () -> LayeredConfigExample.resolve(
                        null, user, diagnostics, Cancellation.NONE)),
                () -> assertThrows(NullPointerException.class, () -> LayeredConfigExample.resolve(
                        system, null, diagnostics, Cancellation.NONE)),
                () -> assertThrows(NullPointerException.class, () -> LayeredConfigExample.resolve(
                        system, user, null, Cancellation.NONE)),
                () -> assertThrows(NullPointerException.class, () -> LayeredConfigExample.resolve(
                        system, user, diagnostics, null)),
                () -> assertThrows(NullPointerException.class, () -> LayeredConfigExample.explain(
                        null, sources, path)),
                () -> assertThrows(NullPointerException.class, () -> LayeredConfigExample.explain(
                        resolution, null, path)),
                () -> assertThrows(NullPointerException.class, () -> LayeredConfigExample.explain(
                        resolution, sources, null)));
        diagnostics.finish();
    }

    @Test
    @DisplayName("layered reading and resolution reject a finished diagnostic collector")
    void rejectsFinishedDiagnostics() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit system = sources.addRoot(SourceText.of("system.conf", ""));
        final SourceUnit user = sources.addRoot(SourceText.of("user.conf", ""));
        final Diagnostics diagnostics = Diagnostics.create();
        diagnostics.finish();

        assertAll(
                () -> assertThrows(IllegalStateException.class, () -> LayeredConfigExample.read(
                        system, LayeredConfigExample.SYSTEM, LayeredConfig.builder(), diagnostics, Cancellation.NONE)),
                () -> assertThrows(IllegalStateException.class, () -> LayeredConfigExample.resolve(
                        system, user, diagnostics, Cancellation.NONE)));
    }

    /**
     * Reads one committed layered-configuration fixture.
     *
     * @param name fixture file name
     * @return complete UTF-8 fixture text
     * @throws UncheckedIOException if the fixture cannot be read
     */
    @NotNull
    private static String readFixture(@NotNull final String name) {
        try {
            return Files.readString(
                    Path.of("src/test/resources/examples/conf-layered").resolve(name),
                    StandardCharsets.UTF_8);
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read conf-layered fixture " + name, exception);
        }
    }

    /**
     * Resolves two named units in one source map.
     *
     * @param systemText lower-precedence source text
     * @param userText higher-precedence source text
     * @return resolution, source map and finished diagnostics
     */
    @NotNull
    private static LayeredRun resolve(@NotNull final String systemText, @NotNull final String userText) {
        final SourceMap sources = SourceMap.create();
        final SourceUnit system = sources.addRoot(SourceText.of("system.conf", systemText));
        final SourceUnit user = sources.addRoot(SourceText.of("user.conf", userText));
        final Diagnostics diagnostics = Diagnostics.create();
        final ConfigResolution resolution = LayeredConfigExample.resolve(
                system, user, diagnostics, Cancellation.NONE);
        return new LayeredRun(resolution, sources, diagnostics.finish());
    }

    /**
     * Holds one completed layered resolution.
     *
     * @param resolution resolution result
     * @param sources shared source map
     * @param diagnostics finished diagnostic list
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record LayeredRun(@NotNull ConfigResolution resolution, @NotNull SourceMap sources,
                              @NotNull DiagnosticList diagnostics) {
    }
}
