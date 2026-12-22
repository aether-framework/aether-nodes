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

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.control.BudgetLimits;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.config.ResolvedConfig;
import de.splatgames.aether.nodes.kit.config.value.BooleanValue;
import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import de.splatgames.aether.nodes.kit.config.value.StringValue;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.testkit.diagnostic.DiagnosticExpectations;
import de.splatgames.aether.nodes.testkit.diagnostic.DiagnosticSnapshots;
import de.splatgames.aether.nodes.testkit.diagnostic.FixApplier;
import de.splatgames.aether.nodes.testkit.fixture.Fixture;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies preprocessing, configuration resolution, schema diagnostics and command behavior.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConfCheckTest {

    @Test
    @DisplayName("checking resolves includes and defaults before suggesting a misspelled key")
    void reportsTheTypoWithItsSuggestion() {
        final String text = "@define PORT 8080\n@include \"defaults.conf\"\n"
                + "[server]\nport = ${PORT}\nhots = backup.example.org\n";
        final ConfFixtures.Checked checked = ConfFixtures.check(text);
        final SourceMap sources = SourceMap.create(ConfLanguage.LANGUAGE.sourceLimits());
        final SourceUnit root = sources.addRoot(
                SourceText.of("app.conf", "# Application settings.\n@define PORT 8080\n"
                        + "@include \"defaults.conf\"\n\n[server]\nport = ${PORT}\n"),
                ResourceId.parse("mem:/app.conf"));
        final Diagnostics diagnostics = ConfLanguage.LANGUAGE.newDiagnostics();
        final String expanded = ConfCheck.PREPROCESSOR.run(PreprocessRequest.of(root, diagnostics)
                        .withResolver(ResourceResolvers.inMemory(ConfFixtures.INCLUDES)))
                .output().text().asString();
        diagnostics.finish();

        assertAll(
                () -> assertEquals(List.of("AN1040"), checked.codes()),
                () -> assertEquals(8080L, checked.config().integer("server", "port")),
                () -> assertEquals("example.org", checked.config().string("server", "host")),
                () -> assertEquals("# Application settings.\n\n[server]\nhost = example.org\n\n\n"
                        + "[server]\nport = 8080\n", expanded));
    }

    @Test
    @DisplayName("the schema suggestion maps back through macro provenance to the physical file")
    void appliesTheSuggestionToThePhysicalFile() {
        final String text = "@define H a\n[server]\nhost = ${H}\nprot = 1\n";
        final ConfFixtures.Checked checked = ConfFixtures.check(text);

        assertEquals(
                "@define H a\n[server]\nhost = ${H}\nport = 1\n",
                FixApplier.apply(checked.diagnostics(), checked.sources(), suggestion -> true)
                        .texts().get(checked.root().id()));
    }

    @Test
    @DisplayName("annotated expectations match macro and typo diagnostics in one physical file")
    void matchesAnnotatedExpectations() {
        final Fixture fixture = Fixture.parse("""
                @define PORT eighty
                [server]
                host = a
                port = ${PORT}
                       ^^^^^^^ error[AN1042]: `server.port` expects integer in 1..65535, found string
                hots = b
                ^^^^ error[AN1040]: unknown key `hots` in `server`
                """);
        final SourceMap sources = SourceMap.create(ConfLanguage.LANGUAGE.sourceLimits());
        final SourceUnit root = sources.addRoot(
                SourceText.of("/main", fixture.single().text()), ResourceId.parse("mem:/main"));
        final Diagnostics diagnostics = ConfLanguage.LANGUAGE.newDiagnostics();
        ConfCheck.check(root, ResourceResolvers.inMemory(ConfFixtures.INCLUDES), Budget.defaults(),
                diagnostics, Cancellation.NONE);
        final DiagnosticList list = diagnostics.finish();

        DiagnosticExpectations.assertMatches(fixture, sources, list);
    }

    @Test
    @DisplayName("macro-produced schema errors render as prose with expansion provenance")
    void rendersMacroErrorsAsProse() {
        final String text = "@define PORT eighty\n@include \"defaults.conf\"\n"
                + "[server]\nport = ${PORT}\n";
        final ConfFixtures.Checked checked = ConfFixtures.check(text);

        assertEquals("""
                -- VALUE HAS THE WRONG TYPE [AN1042] ---------------------------------- app.conf

                server.port expects integer in 1..65535, found string.

                4| port = ${PORT}
                          ^^^^^^^
                Expected integer in 1..65535.

                This comes from the expansion of `PORT`.

                Error: Aborting due to 1 previous error.
                """, DiagnosticSnapshots.prose(checked.diagnostics(), checked.sources()));
    }

    @Test
    @DisplayName("the unknown-key lint can be downgraded without producing an error")
    void downgradesTheUnknownKeyLint() {
        final Diagnostics diagnostics = Diagnostics.create(ConfLanguage.LANGUAGE.diagnosticPolicy().toBuilder()
                .level("unknown-config-key", LintLevel.WARN)
                .build());
        final CheckedRun run = check("[server]\nhost = a\nhots = b\n", diagnostics, Cancellation.NONE,
                Budget.defaults());

        assertAll(
                () -> assertFalse(run.diagnostics().hasErrors()),
                () -> assertTrue(run.rendered().startsWith("warning[AN1040]: unknown key hots in server")));
    }

    @Test
    @DisplayName("an empty value resolves as the empty string and uses equals as its value site")
    void emptyValueIsTheEmptyString() {
        final ConfFixtures.Checked string = ConfFixtures.check("[server]\nhost =\n");
        final ConfFixtures.Checked integer = ConfFixtures.check("[server]\nhost = a\nport =\n");

        assertAll(
                () -> assertEquals("", string.config().string("server", "host")),
                () -> assertEquals(List.of("AN1042"), integer.codes()),
                () -> assertTrue(integer.render().contains("app.conf:3:6")));
    }

    @Test
    @DisplayName("entries before or after a nameless section report CF0001 once each")
    void reportsEntriesOutsideSections() {
        final ConfFixtures.Checked checked = ConfFixtures.check("host = a\n[]\nport = 1\n[server]\nhost\n");

        assertEquals(List.of("AN0200", "AN0200", "CF0001", "CF0001", "AN1041"), checked.codes());
    }

    @Test
    @DisplayName("directive tokens surviving preprocessing report CF0002 with actionable help")
    void reportsUnprocessedDirectives() {
        final ConfFixtures.Checked midLine = ConfFixtures.check("[server] @define X 1\nhost = a\n");
        final ConfFixtures.Checked lone = ConfFixtures.check("@\n[server]\nhost = a\n");
        final ConfFixtures.Checked expanded = ConfFixtures.check("@define AT @x y\n${AT}\n[server]\nhost = a\n");

        assertAll(
                () -> assertEquals(List.of("CF0002"), midLine.codes()),
                () -> assertTrue(midLine.render().contains("directive @define X 1 was not processed")),
                () -> assertEquals(List.of("CF0002"), lone.codes()),
                () -> assertTrue(lone.render().contains("directive @ was not processed")),
                () -> assertEquals(List.of("CF0002"), expanded.codes()),
                () -> assertTrue(expanded.render().contains("in this expansion of `AT`")),
                () -> assertTrue(expanded.render().contains("a directive starts its own line")));
    }

    @Test
    @DisplayName("literal decoding recognizes exact booleans and bounded decimal integers")
    void decodesLiterals() {
        assertAll(
                () -> assertEquals(IntegerValue.of(7), ConfCheck.literal("007")),
                () -> assertEquals(IntegerValue.of(1_000), ConfCheck.literal("1_000")),
                () -> assertEquals(IntegerValue.of(-5), ConfCheck.literal("-5")),
                () -> assertEquals(IntegerValue.of(0), ConfCheck.literal("-0")),
                () -> assertEquals(IntegerValue.of(Long.MAX_VALUE),
                        ConfCheck.literal("9223372036854775807")),
                () -> assertEquals(BooleanValue.of(true), ConfCheck.literal("true")),
                () -> assertEquals(BooleanValue.of(false), ConfCheck.literal("false")),
                () -> assertEquals(StringValue.of("TRUE"), ConfCheck.literal("TRUE")),
                () -> assertEquals(StringValue.of("-"), ConfCheck.literal("-")),
                () -> assertEquals(StringValue.of("--5"), ConfCheck.literal("--5")),
                () -> assertEquals(StringValue.of("9223372036854775808"),
                        ConfCheck.literal("9223372036854775808")),
                () -> assertEquals(StringValue.of("-9223372036854775808"),
                        ConfCheck.literal("-9223372036854775808")),
                () -> assertEquals(StringValue.of("0x1F"), ConfCheck.literal("0x1F")),
                () -> assertEquals(StringValue.of("+5"), ConfCheck.literal("+5")),
                () -> assertEquals(StringValue.of("1.5"), ConfCheck.literal("1.5")),
                () -> assertEquals(StringValue.of("1_"), ConfCheck.literal("1_")),
                () -> assertEquals(StringValue.of("_1"), ConfCheck.literal("_1")),
                () -> assertEquals(StringValue.of(""), ConfCheck.literal("")));
    }

    @Test
    @DisplayName("schema checks report value kinds and integer range precisely")
    void checksValuesAgainstTheSchema() {
        final ConfFixtures.Checked checked = ConfFixtures.check(
                "[server]\nhost = true\nport = -5\n");

        assertEquals(List.of("AN1043", "AN1042"), checked.codes());
    }

    @Test
    @DisplayName("later entries win without a duplicate diagnostic")
    void laterEntryWins() {
        final ConfFixtures.Checked checked = ConfFixtures.check(
                "[server]\nhost = first\nhost = second\n");

        assertAll(
                () -> assertEquals("second", checked.config().string("server", "host")),
                () -> assertTrue(checked.codes().isEmpty()));
    }

    @Test
    @DisplayName("unknown substitutions remain verbatim while escaped substitutions lose one dollar")
    void keepsUnknownMacrosVerbatim() {
        final ConfFixtures.Checked unknown = ConfFixtures.check("[server]\nhost = ${HOST}\n");
        final ConfFixtures.Checked escaped = ConfFixtures.check("[server]\nhost = $${HOME}\n");

        assertAll(
                () -> assertEquals(List.of("AN0448"), unknown.codes()),
                () -> assertEquals("${HOST}", unknown.config().string("server", "host")),
                () -> assertEquals("${HOME}", escaped.config().string("server", "host")));
    }

    @Test
    @DisplayName("conditional directives select the active host definition")
    void evaluatesConditionals() {
        final ConfFixtures.Checked debug = ConfFixtures.check("@define DEBUG\n[server]\n@if defined DEBUG\n"
                + "host = debug.local\n@else\nhost = prod.local\n@endif\n");
        final ConfFixtures.Checked production = ConfFixtures.check("[server]\n@if defined DEBUG\n"
                + "host = debug.local\n@else\nhost = prod.local\n@endif\n");

        assertAll(
                () -> assertEquals("debug.local", debug.config().string("server", "host")),
                () -> assertEquals("prod.local", production.config().string("server", "host")));
    }

    @Test
    @DisplayName("checking accepts a standalone source unit without resource identity")
    void checksStandaloneUnits() {
        final SourceUnit root = SourceUnit.standalone(SourceText.of(
                "standalone.conf", "[server]\nhost = a\n"));
        final Diagnostics diagnostics = ConfLanguage.LANGUAGE.newDiagnostics();
        final ResolvedConfig config = ConfCheck.check(
                root, ResourceResolvers.denyAll(), Budget.defaults(), diagnostics, Cancellation.NONE);
        final DiagnosticList list = diagnostics.finish();

        assertAll(
                () -> assertEquals("a", config.string("server", "host")),
                () -> assertFalse(list.hasErrors()));
    }

    @Test
    @DisplayName("checking rejects a finished diagnostic collector")
    void rejectsFinishedDiagnostics() {
        final SourceUnit root = SourceUnit.standalone(SourceText.of("app.conf", ""));
        final Diagnostics diagnostics = ConfLanguage.LANGUAGE.newDiagnostics();
        diagnostics.finish();
        final Diagnostics parent = ConfLanguage.LANGUAGE.newDiagnostics();
        final Diagnostics joined = parent.fork();
        parent.join(joined);

        assertAll(
                () -> assertThrows(IllegalStateException.class, () -> ConfCheck.check(
                        root, ResourceResolvers.denyAll(), Budget.defaults(), diagnostics, Cancellation.NONE)),
                () -> assertThrows(IllegalStateException.class, () -> ConfCheck.check(
                        root, ResourceResolvers.denyAll(), Budget.defaults(), joined, Cancellation.NONE)));
        parent.finish();
    }

    @Test
    @DisplayName("pre-cancellation propagates and leaves the diagnostic collector open")
    void cancellationPropagates() {
        final SourceMap sources = SourceMap.create(ConfLanguage.LANGUAGE.sourceLimits());
        final SourceUnit root = sources.addRoot(SourceText.of("app.conf", "[server]\nhost = a\n"));
        final Diagnostics diagnostics = ConfLanguage.LANGUAGE.newDiagnostics();
        try (CancellationSource source = CancellationSource.create()) {
            source.cancel();
            assertThrows(CancelledException.class, () -> ConfCheck.check(
                    root, ResourceResolvers.denyAll(), Budget.defaults(), diagnostics, source.token()));
        }

        assertDoesNotThrow(diagnostics::finish);
    }

    @Test
    @DisplayName("cancellation observed at any poll never returns a partial configuration")
    void cancellationAtAnyPollNeverYieldsAResult() {
        final String text = "# Application settings.\n@define PORT 8080\n@include \"defaults.conf\"\n\n"
                + "[server]\nport = ${PORT}\n";
        boolean threw = false;
        boolean returned = false;
        for (int at = 1; at <= 64; at++) {
            final ConfFixtures.CountingCancellation cancellation = new ConfFixtures.CountingCancellation(at);
            final Diagnostics diagnostics = ConfLanguage.LANGUAGE.newDiagnostics();
            try {
                check(text, diagnostics, cancellation, Budget.defaults());
                returned = true;
                assertTrue(cancellation.polls() < at);
            } catch (final CancelledException ignored) {
                threw = true;
                diagnostics.finish();
            }
        }

        assertTrue(threw);
        assertTrue(returned);
    }

    @Test
    @DisplayName("preprocessing budget exhaustion is diagnostic and the accepted prefix is still checked")
    void budgetExhaustionIsADiagnostic() {
        final StringBuilder text = new StringBuilder("@define A x\n[server]\nhost = a\n");
        for (int index = 0; index < 50; index++) {
            text.append('k').append(index).append(" = ${A}\n");
        }
        final CheckedRun run = check(
                text.toString(),
                ConfLanguage.LANGUAGE.newDiagnostics(),
                Cancellation.NONE,
                Budget.create(BudgetLimits.defaults().withMaxSteps(10)));

        assertAll(
                () -> assertEquals("AN0600", run.codes().getFirst()),
                () -> assertEquals("a", run.config().string("server", "host")));
    }

    @Test
    @DisplayName("file checking resolves includes, reports cycles and strips a UTF-8 BOM")
    void runChecksFilesAndIncludes(@NotNull @TempDir final Path directory) throws IOException {
        final Path app = directory.resolve("app.conf");
        final Path defaults = directory.resolve("defaults.conf");
        Files.writeString(defaults, "[server]\nhost = example.org\nprot = 9\n", StandardCharsets.UTF_8);
        Files.writeString(app, "@define PORT 8080\n@include \"defaults.conf\"\n[server]\n"
                + "port = ${PORT}\nhots = backup.example.org\n", StandardCharsets.UTF_8);
        final StringBuilder errors = new StringBuilder();
        final int invalid = ConfCheck.run(app, errors);
        final String rendered = errors.toString()
                .replace(directory.toString(), "<DIR>")
                .replace(String.valueOf(ResourceId.file(directory.toRealPath()).toPath()), "<DIR>")
                .replace("<DIR>" + File.separator, "<DIR>/");

        Files.writeString(app, "[server]\nhost = a\n", StandardCharsets.UTF_8);
        final StringBuilder validErrors = new StringBuilder();
        final int valid = ConfCheck.run(app, validErrors);
        final Path cycle = directory.resolve("cycle.conf");
        Files.writeString(cycle, "@include \"cycle.conf\"\n", StandardCharsets.UTF_8);
        final StringBuilder cycleErrors = new StringBuilder();
        final int cyclic = ConfCheck.run(cycle, cycleErrors);
        final StringBuilder missingErrors = new StringBuilder();
        final int missing = ConfCheck.run(directory.resolve("missing.conf"), missingErrors);
        Files.write(app, concat(new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF},
                "[server]\nhost = a\n".getBytes(StandardCharsets.UTF_8)));
        final StringBuilder bomErrors = new StringBuilder();
        final int bom = ConfCheck.run(app, bomErrors);

        assertAll(
                () -> assertEquals(1, invalid),
                () -> assertEquals("""
                        error[AN1040]: unknown key prot in server
                         --> <DIR>/defaults.conf:3:1
                          |
                        3 | prot = 9
                          | ^^^^ unknown key help: a key with a similar name exists: `port`
                          |
                          | = note: in file included from <DIR>/app.conf:2:1

                        error[AN1040]: unknown key hots in server
                         --> <DIR>/app.conf:5:1
                          |
                        5 | hots = backup.example.org
                          | ^^^^ unknown key help: a key with a similar name exists: `host`

                        error: aborting due to 2 previous errors
                        for more information about this error, try `conf --explain AN1040`
                        """, rendered),
                () -> assertEquals(0, valid),
                () -> assertEquals("", validErrors.toString()),
                () -> assertEquals(1, cyclic),
                () -> assertTrue(cycleErrors.toString().contains("error[AN0402]: include cycle:")),
                () -> assertEquals(1, missing),
                () -> assertTrue(missingErrors.toString().startsWith("error[AN0001]: cannot read ")),
                () -> assertTrue(missingErrors.toString().contains(": no such file")),
                () -> assertEquals(0, bom),
                () -> assertEquals("", bomErrors.toString()));
    }

    @Test
    @DisplayName("the explain command resolves framework and language resources")
    void explainsFrameworkAndLanguageCodes() throws IOException {
        final StringBuilder language = new StringBuilder();
        final StringBuilder framework = new StringBuilder();
        final StringBuilder unknown = new StringBuilder();
        final StringBuilder unavailable = new StringBuilder();

        assertAll(
                () -> assertEquals(0, ConfCheck.explain("cf0001", language)),
                () -> assertEquals(
                        ConfCodes.SPACE.explanation(ConfCodes.ENTRY_OUTSIDE_SECTION), language.toString()),
                () -> assertEquals(0, ConfCheck.explain("AN1040", framework)),
                () -> assertTrue(framework.toString().startsWith("# AN1040")),
                () -> assertEquals(1, ConfCheck.explain("AN9999", unknown)),
                () -> assertEquals("unknown diagnostic code AN9999\n", unknown.toString()),
                () -> assertEquals(1, ConfCheck.explain("AN0290", unavailable)),
                () -> assertEquals("no explanation for AN0290\n", unavailable.toString()));
    }

    @Test
    @DisplayName("command dispatch accepts check and explain and rejects other shapes")
    void commandDispatches(@NotNull @TempDir final Path directory) throws IOException {
        final StringBuilder out = new StringBuilder();
        final StringBuilder err = new StringBuilder();
        final int usage = ConfCheck.command(new String[0], out, err);
        final int explain = ConfCheck.command(new String[]{"--explain", "CF0002"}, out, err);
        final int check = ConfCheck.command(
                new String[]{"check", directory.resolve("missing.conf").toString()}, out, new StringBuilder());
        final String invalidPath = Character.toString(0);

        assertAll(
                () -> assertEquals(2, usage),
                () -> assertEquals("usage: conf check FILE | conf --explain CODE\n", err.toString()),
                () -> assertEquals(0, explain),
                () -> assertEquals(1, check),
                () -> assertThrows(InvalidPathException.class, () -> ConfCheck.command(
                        new String[]{"check", invalidPath}, new StringBuilder(), new StringBuilder())));
    }

    @Test
    @DisplayName("the committed conf-project input runs through the command route")
    void checksCommittedProject() throws IOException {
        final Path project = Path.of("src/test/resources/examples/conf-project/app.conf");
        final Path corpus = Path.of("src/test/resources/examples/conf/ok/app.conf");
        final StringBuilder out = new StringBuilder();
        final StringBuilder err = new StringBuilder();

        assertArrayEquals(Files.readAllBytes(corpus), Files.readAllBytes(project));
        assertEquals(0, ConfCheck.command(new String[]{"check", project.toString()}, out, err));
        assertEquals("", out.toString());
        assertEquals("", err.toString());
    }

    @Test
    @DisplayName("public checking entry points reject null arguments")
    void rejectsNulls() {
        final SourceMap sources = SourceMap.create(ConfLanguage.LANGUAGE.sourceLimits());
        final SourceUnit root = sources.addRoot(SourceText.of("app.conf", ""));
        final Diagnostics diagnostics = ConfLanguage.LANGUAGE.newDiagnostics();

        assertAll(
                () -> assertThrows(NullPointerException.class, () -> ConfCheck.check(
                        null, ResourceResolvers.denyAll(), Budget.defaults(), diagnostics, Cancellation.NONE)),
                () -> assertThrows(NullPointerException.class, () -> ConfCheck.check(
                        root, null, Budget.defaults(), diagnostics, Cancellation.NONE)),
                () -> assertThrows(NullPointerException.class, () -> ConfCheck.check(
                        root, ResourceResolvers.denyAll(), null, diagnostics, Cancellation.NONE)),
                () -> assertThrows(NullPointerException.class, () -> ConfCheck.check(
                        root, ResourceResolvers.denyAll(), Budget.defaults(), null, Cancellation.NONE)),
                () -> assertThrows(NullPointerException.class, () -> ConfCheck.check(
                        root, ResourceResolvers.denyAll(), Budget.defaults(), diagnostics, null)),
                () -> assertThrows(NullPointerException.class, () -> ConfCheck.run(null, new StringBuilder())),
                () -> assertThrows(NullPointerException.class, () -> ConfCheck.run(Path.of("x"), null)),
                () -> assertThrows(NullPointerException.class, () -> ConfCheck.explain(null, new StringBuilder())),
                () -> assertThrows(NullPointerException.class, () -> ConfCheck.explain("CF0001", null)),
                () -> assertThrows(NullPointerException.class, () -> ConfCheck.command(
                        null, new StringBuilder(), new StringBuilder())),
                () -> assertThrows(NullPointerException.class, () -> ConfCheck.command(
                        new String[0], null, new StringBuilder())),
                () -> assertThrows(NullPointerException.class, () -> ConfCheck.command(
                        new String[0], new StringBuilder(), null)));
    }

    /**
     * Checks text with caller-selected diagnostics, cancellation and budget.
     *
     * @param text complete root text
     * @param diagnostics open collector
     * @param cancellation cancellation signal
     * @param budget preprocessing budget
     * @return completed run values
     */
    @NotNull
    private static CheckedRun check(@NotNull final String text, @NotNull final Diagnostics diagnostics,
                                    @NotNull final Cancellation cancellation, @NotNull final Budget budget) {
        final SourceMap sources = SourceMap.create(ConfLanguage.LANGUAGE.sourceLimits());
        final SourceUnit root = sources.addRoot(
                SourceText.of("app.conf", text), ResourceId.parse("mem:/app.conf"));
        final ResolvedConfig config = ConfCheck.check(
                root, ResourceResolvers.inMemory(ConfFixtures.INCLUDES), budget, diagnostics, cancellation);
        final DiagnosticList list = diagnostics.finish();
        final List<String> codes = new ArrayList<>();
        list.all().forEach(diagnostic -> codes.add(Objects.requireNonNull(diagnostic.code()).id()));
        return new CheckedRun(config, list, ConfLanguage.LANGUAGE.render(list, sources), List.copyOf(codes));
    }

    /**
     * Concatenates two byte arrays for one UTF-8 BOM fixture.
     *
     * @param first prefix bytes
     * @param second content bytes
     * @return concatenated bytes
     */
    @NotNull
    private static byte[] concat(@NotNull final byte[] first, @NotNull final byte[] second) {
        final byte[] result = new byte[first.length + second.length];
        System.arraycopy(first, 0, result, 0, first.length);
        System.arraycopy(second, 0, result, first.length, second.length);
        return result;
    }

    /**
     * Holds one custom checking run.
     *
     * @param config resolved configuration
     * @param diagnostics finished diagnostics
     * @param rendered human rendering
     * @param codes ordered code ids
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record CheckedRun(@NotNull ResolvedConfig config, @NotNull DiagnosticList diagnostics,
                              @NotNull String rendered, @NotNull List<String> codes) {
    }
}
