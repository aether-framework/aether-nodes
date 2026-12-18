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

package de.splatgames.aether.nodes.process.toolchain;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.process.exec.Command;
import de.splatgames.aether.nodes.process.exec.ExecOutcome;
import de.splatgames.aether.nodes.process.exec.ExecResult;
import de.splatgames.aether.nodes.process.exec.ExecResults;
import de.splatgames.aether.nodes.process.exec.StartFailure;
import de.splatgames.aether.nodes.process.internal.OsFamily;
import de.splatgames.aether.nodes.process.toolchain.diagnostic.ParsedToolOutput;
import de.splatgames.aether.nodes.process.toolchain.diagnostic.ToolDiagnostic;
import de.splatgames.aether.nodes.process.toolchain.diagnostic.ToolLocation;
import de.splatgames.aether.nodes.process.toolchain.diagnostic.ToolSeverity;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies process-free execution classification and diagnostic conversion.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ResultDiagnosticsTest {

    @Test
    @DisplayName("missing and non-executable programs become unavailable while other start failures remain failed")
    void classifiesStartFailures() {
        final Invocation invocation = invocation(ParsedToolOutput.empty(), false);
        final ExecResult missing = ExecResults.of(
                command(invocation),
                new ExecOutcome.FailedToStart(StartFailure.PROGRAM_NOT_FOUND, "program was not found"),
                "");
        final ExecResult rejected = ExecResults.of(
                command(invocation),
                new ExecOutcome.FailedToStart(StartFailure.ARGUMENT_REJECTED, "invalid command argument 0"),
                "");

        final ToolResult unavailable = ResultDiagnostics.classify(invocation, missing, OsFamily.LINUX, null);
        final ToolResult failed = ResultDiagnostics.classify(invocation, rejected, OsFamily.LINUX, null);

        assertThat(unavailable).isInstanceOf(ToolResult.Unavailable.class);
        assertThat(unavailable.diagnostics()).singleElement().satisfies(diagnostic -> {
            assertThat(diagnostic.code()).isSameAs(ToolchainCodes.TOOL_UNAVAILABLE);
            assertThat(diagnostic.notes().get(0).message().toPlainString())
                    .contains("could not be started: program was not found");
        });
        assertThat(failed).isInstanceOf(ToolResult.Failed.class);
        assertThat(failed.diagnostics()).extracting(Diagnostic::code).containsExactlyElementsOf(rejected.diagnostics()
                .stream().map(Diagnostic::code).toList());
    }

    @Test
    @DisplayName("timeouts and output-limit terminations stay ordinary failures without parsing stderr")
    void classifiesFrameworkTerminations() {
        final Invocation invocation = Invocation.builder(installation())
                .parser((stderr, structured) -> {
                    throw new AssertionError("parser must not run");
                })
                .build();
        final ExecResult timedOut = ExecResults.of(
                command(invocation), new ExecOutcome.TimedOut(Duration.ofSeconds(1), 0), "ignored");
        final ExecResult outputLimit = ExecResults.of(
                command(invocation), new ExecOutcome.OutputLimitExceeded(100, 0), "ignored");

        assertThat(ResultDiagnostics.classify(invocation, timedOut, OsFamily.LINUX, null))
                .isInstanceOf(ToolResult.Failed.class)
                .extracting(result -> result.diagnostics().get(0).code())
                .isEqualTo(de.splatgames.aether.nodes.process.exec.ExecCodes.TIMED_OUT);
        assertThat(ResultDiagnostics.classify(invocation, outputLimit, OsFamily.LINUX, null))
                .isInstanceOf(ToolResult.Failed.class)
                .extracting(result -> result.diagnostics().get(0).code())
                .isEqualTo(de.splatgames.aether.nodes.process.exec.ExecCodes.OUTPUT_LIMIT_EXCEEDED);
    }

    @Test
    @DisplayName("generated framework terminations preserve their declared inputs")
    void preservesGeneratedFrameworkTermination(@NotNull @TempDir final Path temporary) throws Exception {
        final Path input = Files.writeString(temporary.resolve("generated.c"), "int main(void) {}");
        final Path preserved = temporary.resolve("preserved");
        final Invocation invocation = Invocation.builder(installation())
                .generatedCode(true)
                .input(input)
                .build();
        final ExecResult timedOut = ExecResults.of(
                command(invocation), new ExecOutcome.TimedOut(Duration.ofSeconds(1), 0), "ignored");

        final ToolResult result = ResultDiagnostics.classify(
                invocation, timedOut, OsFamily.LINUX, preserved);

        assertThat(result).isInstanceOf(ToolResult.Failed.class);
        assertThat(result.diagnostics().get(0).notes())
                .extracting(note -> note.message().toPlainString())
                .anyMatch(message -> message.startsWith("inputs preserved at "));
        try (final var bundles = Files.list(preserved)) {
            assertThat(bundles).singleElement().satisfies(bundle ->
                    assertThat(bundle.resolve("generated.c")).hasContent("int main(void) {}"));
        }
    }

    @Test
    @DisplayName("failed generated runs and crashes report preservation failures without changing their result shape")
    void reportsInputPreservationFailure(@NotNull @TempDir final Path temporary) throws Exception {
        final Path input = Files.writeString(temporary.resolve("generated.c"), "int main(void) {}");
        final Path notDirectory = Files.writeString(temporary.resolve("not-a-directory"), "x");
        final Invocation failedInvocation = Invocation.builder(installation())
                .generatedCode(true)
                .input(input)
                .parser((stderr, structured) -> new ParsedToolOutput(List.of(
                        ToolDiagnostic.of(ToolSeverity.ERROR, "bad generated code")), 0))
                .build();
        final Invocation crashInvocation = Invocation.builder(installation())
                .generatedCode(true)
                .input(input)
                .parser((stderr, structured) -> new ParsedToolOutput(List.of(
                        ToolDiagnostic.of(ToolSeverity.ICE, "compiler crashed")), 0))
                .build();

        final ToolResult failed = ResultDiagnostics.classify(
                failedInvocation,
                ExecResults.exited(command(failedInvocation), 1, "", ""),
                OsFamily.LINUX,
                notDirectory);
        final ToolResult.Crashed crashed = (ToolResult.Crashed) ResultDiagnostics.classify(
                crashInvocation,
                ExecResults.exited(command(crashInvocation), 1, "", ""),
                OsFamily.LINUX,
                notDirectory);

        assertThat(failed).isInstanceOf(ToolResult.Failed.class);
        assertThat(failed.diagnostics().get(0).code()).isSameAs(ToolchainCodes.GENERATED_CODE_REJECTED);
        assertThat(failed.diagnostics().get(0).notes()).extracting(note -> note.message().toPlainString())
                .contains("inputs could not be preserved in " + notDirectory);
        assertThat(crashed.preservedInputs()).isNull();
        assertThat(crashed.diagnostics()).singleElement().satisfies(diagnostic -> {
            assertThat(diagnostic.code()).isSameAs(ToolchainCodes.TOOL_CRASHED);
            assertThat(diagnostic.notes()).extracting(note -> note.message().toPlainString())
                    .contains("inputs could not be preserved in " + notDirectory);
        });
    }

    @Test
    @DisplayName("a parsed ICE or POSIX signal-shaped exit becomes a crash")
    void classifiesCrashes() {
        final ToolDiagnostic ice = ToolDiagnostic.of(ToolSeverity.ICE, "internal compiler error: broken");
        final Invocation iceInvocation = invocation(new ParsedToolOutput(List.of(ice), 0), true);
        final Invocation signalInvocation = invocation(ParsedToolOutput.empty(), false);
        final ExecResult iceExec = ExecResults.exited(command(iceInvocation), 1, "", "crash output");
        final ExecResult signalExec = ExecResults.exited(command(signalInvocation), 137, "", "killed");

        final ToolResult.Crashed iceResult = (ToolResult.Crashed) ResultDiagnostics.classify(
                iceInvocation, iceExec, OsFamily.LINUX, null);
        final ToolResult.Crashed signalResult = (ToolResult.Crashed) ResultDiagnostics.classify(
                signalInvocation, signalExec, OsFamily.LINUX, null);
        final ToolResult windows = ResultDiagnostics.classify(
                signalInvocation, signalExec, OsFamily.WINDOWS, null);

        assertThat(iceResult.diagnostics()).singleElement().satisfies(diagnostic -> {
            assertThat(diagnostic.code()).isSameAs(ToolchainCodes.TOOL_CRASHED);
            assertThat(diagnostic.message().toPlainString())
                    .isEqualTo("`tool` crashed: internal compiler error: broken");
        });
        assertThat(signalResult.diagnostics().get(0).message().toPlainString())
                .isEqualTo("`tool` crashed: terminated by signal 9");
        assertThat(windows).isInstanceOf(ToolResult.Failed.class);
    }

    @Test
    @DisplayName("an ICE message with exit zero does not override successful execution")
    void ignoresIceOnSuccessfulExit() {
        final Invocation invocation = invocation(new ParsedToolOutput(
                List.of(ToolDiagnostic.of(ToolSeverity.ICE, "internal compiler error")), 0), false);
        final ExecResult exec = ExecResults.exited(command(invocation), 0, "", "");

        assertThat(ResultDiagnostics.classify(invocation, exec, OsFamily.LINUX, null))
                .isInstanceOf(ToolResult.Succeeded.class)
                .satisfies(result -> assertThat(result.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("exit zero succeeds only when every declared output exists")
    void requiresDeclaredOutputs(@NotNull @TempDir final Path directory) throws Exception {
        final Path present = Files.writeString(directory.resolve("present.o"), "object");
        final Path missing = directory.resolve("missing.o");
        final Invocation success = Invocation.builder(installation())
                .output(present)
                .parser((stderr, structured) -> ParsedToolOutput.empty())
                .build();
        final Invocation failure = Invocation.builder(installation())
                .output(present)
                .output(missing)
                .parser((stderr, structured) -> ParsedToolOutput.empty())
                .build();
        final ExecResult successExec = ExecResults.exited(command(success), 0, "", "");
        final ExecResult failureExec = ExecResults.exited(command(failure), 0, "", "");

        assertThat(ResultDiagnostics.classify(success, successExec, OsFamily.LINUX, null))
                .isInstanceOf(ToolResult.Succeeded.class)
                .extracting(result -> ((ToolResult.Succeeded) result).outputs())
                .isEqualTo(List.of(present));
        assertThat(ResultDiagnostics.classify(failure, failureExec, OsFamily.LINUX, null))
                .isInstanceOf(ToolResult.Failed.class)
                .satisfies(result -> assertThat(result.diagnostics().getLast().message().toPlainString())
                        .isEqualTo("tool exited successfully without producing " + missing));
    }

    @Test
    @DisplayName("generated errors and warnings use coded diagnostics with mapped labels")
    void convertsGeneratedDiagnostics() {
        final SourceUnit unit = SourceMap.create().addRoot(SourceText.of("guest.tiny", "abcdef"));
        final Span span = unit.span(2, 4);
        final ToolLocation location = ToolLocation.of("k1", 3, 5, ToolLocation.ColumnKind.BYTE);
        final ToolDiagnostic error = new ToolDiagnostic(
                ToolSeverity.ERROR,
                "bad generated code",
                "-Wbad",
                location,
                List.of(new ToolDiagnostic(ToolSeverity.NOTE, "expanded here", null, location, List.of())));
        final ToolDiagnostic warning = ToolDiagnostic.of(ToolSeverity.WARNING, "suspicious generated code");
        final Invocation invocation = Invocation.builder(installation())
                .generatedCode(true)
                .parser((stderr, structured) -> new ParsedToolOutput(List.of(error, warning), 0))
                .mapper(toolLocation -> span)
                .build();
        final ExecResult exec = ExecResults.exited(command(invocation), 1, "", "");

        final ToolResult result = ResultDiagnostics.classify(invocation, exec, OsFamily.LINUX, null);

        assertThat(result.diagnostics()).extracting(Diagnostic::code)
                .containsExactly(ToolchainCodes.GENERATED_CODE_REJECTED, ToolchainCodes.GENERATED_CODE_WARNING);
        final Diagnostic converted = result.diagnostics().get(0);
        assertThat(converted.message().toPlainString())
                .isEqualTo("the backend produced code that `tool` rejected: bad generated code");
        assertThat(converted.labels()).singleElement().satisfies(label -> {
            assertThat(label.span()).isEqualTo(span);
            assertThat(label.message().toPlainString()).isEqualTo("generated from here");
        });
        assertThat(converted.notes()).extracting(note -> note.message().toPlainString())
                .containsExactly("tool option: -Wbad", "expanded here");
        assertThat(converted.notes().get(1).labels()).singleElement()
                .satisfies(label -> assertThat(label.span()).isEqualTo(span));
    }

    @Test
    @DisplayName("ordinary tool messages become codeless diagnostics and retain unmapped locations")
    void convertsOrdinaryDiagnostics() {
        final ToolDiagnostic error = new ToolDiagnostic(
                ToolSeverity.ERROR,
                "bad input",
                null,
                ToolLocation.of("input.c", 4, 2, ToolLocation.ColumnKind.UNKNOWN),
                List.of());
        final ToolDiagnostic note = ToolDiagnostic.of(ToolSeverity.NOTE, "driver detail");
        final Invocation invocation = invocation(new ParsedToolOutput(List.of(error, note), 0), false);
        final ExecResult exec = ExecResults.exited(command(invocation), 1, "", "");

        final ToolResult result = ResultDiagnostics.classify(invocation, exec, OsFamily.LINUX, null);

        assertThat(result.diagnostics()).hasSize(2);
        assertThat(result.diagnostics()).extracting(Diagnostic::code).containsExactly(null, null);
        assertThat(result.diagnostics()).extracting(Diagnostic::severity)
                .containsExactly(Severity.ERROR, Severity.INFO);
        assertThat(result.diagnostics()).extracting(diagnostic -> diagnostic.message().toPlainString())
                .containsExactly("tool: bad input", "tool: driver detail");
        assertThat(result.diagnostics().get(0).notes()).singleElement()
                .satisfies(noteValue -> assertThat(noteValue.message().toPlainString()).isEqualTo("at input.c:4:2"));
    }

    @Test
    @DisplayName("undefined symbols are demangled without source labels")
    void convertsUndefinedSymbols() {
        final ToolDiagnostic undefined = new ToolDiagnostic(
                ToolSeverity.ERROR,
                "undefined reference to `an_foo'",
                null,
                ToolLocation.of("generated.c", 7, 1, ToolLocation.ColumnKind.BYTE),
                List.of());
        final Invocation invocation = Invocation.builder(installation())
                .generatedCode(true)
                .parser((stderr, structured) -> new ParsedToolOutput(List.of(undefined), 0))
                .mapper(location -> {
                    throw new AssertionError("linker location must not be mapped");
                })
                .demangler(symbol -> symbol.equals("an_foo") ? "foo" : null)
                .build();
        final ExecResult exec = ExecResults.exited(command(invocation), 1, "", "");

        final Diagnostic diagnostic = ResultDiagnostics.classify(
                invocation, exec, OsFamily.LINUX, null).diagnostics().get(0);

        assertThat(diagnostic.code()).isSameAs(ToolchainCodes.UNDEFINED_SYMBOL);
        assertThat(diagnostic.message().toPlainString()).isEqualTo("linking failed: undefined symbol `foo`");
        assertThat(diagnostic.labels()).isEmpty();
        assertThat(diagnostic.notes()).extracting(note -> note.message().toPlainString())
                .containsExactly("linker symbol: an_foo");
    }

    @Test
    @DisplayName("generated linker configuration failures stay user errors and suppress redundant summaries")
    void convertsGeneratedLinkerFailuresAsUserErrors() {
        final ToolDiagnostic undefined = ToolDiagnostic.of(ToolSeverity.ERROR, "undefined symbol: missing_symbol");
        final ToolDiagnostic linkerSummary = ToolDiagnostic.of(
                ToolSeverity.ERROR, "linker command failed with exit code 1 (use -v to see invocation)");
        final ToolDiagnostic missingLibrary = ToolDiagnostic.of(
                ToolSeverity.ERROR, "cannot find -lnope: No such file or directory");
        final ToolDiagnostic gnuSummary = ToolDiagnostic.of(ToolSeverity.ERROR, "ld returned 1 exit status");
        final Invocation invocation = Invocation.builder(installation())
                .generatedCode(true)
                .parser((stderr, structured) -> new ParsedToolOutput(
                        List.of(undefined, linkerSummary, missingLibrary, gnuSummary), 0))
                .build();
        final ExecResult exec = ExecResults.exited(command(invocation), 1, "", "");

        final ToolResult result = ResultDiagnostics.classify(invocation, exec, OsFamily.LINUX, null);

        assertThat(result.diagnostics()).extracting(Diagnostic::code)
                .containsExactly(ToolchainCodes.UNDEFINED_SYMBOL, null);
        assertThat(result.diagnostics()).extracting(Diagnostic::severity)
                .containsExactly(Severity.ERROR, Severity.ERROR);
        assertThat(result.diagnostics().get(1).message().toPlainString())
                .isEqualTo("tool: cannot find -lnope: No such file or directory");
    }

    @Test
    @DisplayName("flattened child notes retain sixteen entries and report the omitted count")
    void capsFlattenedNotes() {
        final List<ToolDiagnostic> children = new ArrayList<>();
        for (int index = 0; index < 18; index++) {
            children.add(ToolDiagnostic.of(ToolSeverity.NOTE, "note " + index));
        }
        final ToolDiagnostic error = new ToolDiagnostic(
                ToolSeverity.ERROR, "bad", null, null, children);
        final Invocation invocation = invocation(new ParsedToolOutput(List.of(error), 0), false);
        final ExecResult exec = ExecResults.exited(command(invocation), 1, "", "");

        final Diagnostic diagnostic = ResultDiagnostics.classify(
                invocation, exec, OsFamily.LINUX, null).diagnostics().get(0);

        assertThat(diagnostic.notes()).hasSize(17);
        assertThat(diagnostic.notes().get(0).message().toPlainString()).isEqualTo("note 0");
        assertThat(diagnostic.notes().get(15).message().toPlainString()).isEqualTo("note 15");
        assertThat(diagnostic.notes().get(16).message().toPlainString()).isEqualTo("and 2 more");
    }

    @Test
    @DisplayName("failed runs append unparsed-output warnings and an execution fallback when needed")
    void reportsUnparsedOutputAndFallback() {
        final Invocation unparsed = invocation(new ParsedToolOutput(List.of(), 3), false);
        final ExecResult unparsedExec = ExecResults.exited(
                command(unparsed), 3, "", "line one\nline two\nline three\n");
        final Invocation empty = invocation(ParsedToolOutput.empty(), false);
        final ExecResult emptyExec = ExecResults.exited(command(empty), 3, "", "");

        final ToolResult unparsedResult = ResultDiagnostics.classify(
                unparsed, unparsedExec, OsFamily.LINUX, null);
        final ToolResult emptyResult = ResultDiagnostics.classify(empty, emptyExec, OsFamily.LINUX, null);

        assertThat(unparsedResult.diagnostics()).extracting(Diagnostic::code)
                .containsExactly(
                        ToolchainCodes.UNPARSED_OUTPUT,
                        de.splatgames.aether.nodes.process.exec.ExecCodes.EXIT_FAILURE);
        assertThat(unparsedResult.diagnostics().get(0).message().toPlainString())
                .isEqualTo("3 lines of `tool` output could not be interpreted");
        assertThat(emptyResult.diagnostics()).extracting(Diagnostic::code)
                .containsExactly(de.splatgames.aether.nodes.process.exec.ExecCodes.EXIT_FAILURE);
        final Invocation singular = invocation(new ParsedToolOutput(List.of(), 1), false);
        final ToolResult singularResult = ResultDiagnostics.classify(
                singular,
                ExecResults.exited(command(singular), 3, "", "one line\n"),
                OsFamily.LINUX,
                null);
        assertThat(singularResult.diagnostics().get(0).message().toPlainString())
                .isEqualTo("1 line of `tool` output could not be interpreted");
    }

    @Test
    @DisplayName("truncated structured captures retain the unparsed fallback diagnostic")
    void reportsTruncatedStructuredCapture() {
        final Invocation invocation = Invocation.builder(installation())
                .parser(de.splatgames.aether.nodes.process.toolchain.diagnostic.DiagnosticParsers.gccJson())
                .build();
        final String head = "[{\"kind\":\"error\",\"message\":\"cut";
        final ExecResult exec = ExecResults.truncatedStderr(
                command(invocation), 1, head, "", head.length() + 1L);

        final ToolResult result = ResultDiagnostics.classify(invocation, exec, OsFamily.LINUX, null);

        assertThat(result).isInstanceOf(ToolResult.Failed.class);
        assertThat(result.diagnostics()).extracting(Diagnostic::code).containsExactly(
                ToolchainCodes.UNPARSED_OUTPUT,
                de.splatgames.aether.nodes.process.exec.ExecCodes.EXIT_FAILURE);
    }

    @Test
    @DisplayName("tool messages are cut surrogate-safely at two thousand forty-eight units")
    void boundsToolMessages() {
        final String message = "a".repeat(2_044) + "😀" + "tail";
        final Invocation invocation = invocation(new ParsedToolOutput(
                List.of(ToolDiagnostic.of(ToolSeverity.ERROR, message)), 0), false);
        final ExecResult exec = ExecResults.exited(command(invocation), 1, "", "");

        final String converted = ResultDiagnostics.classify(
                invocation, exec, OsFamily.LINUX, null).diagnostics().get(0).message().toPlainString();

        assertThat(converted).startsWith("tool: ").endsWith("...");
        assertThat(converted.substring("tool: ".length())).hasSize(2_047);
        assertThat(converted).doesNotContain("\uD83D", "\uDE00", "tail");

        final ToolDiagnostic withChild = new ToolDiagnostic(
                ToolSeverity.ERROR,
                "root",
                null,
                null,
                List.of(ToolDiagnostic.of(ToolSeverity.NOTE, message)));
        final Invocation childInvocation = invocation(
                new ParsedToolOutput(List.of(withChild), 0), false);
        final ExecResult childExec = ExecResults.exited(command(childInvocation), 1, "", "");
        final String child = ResultDiagnostics.classify(
                childInvocation, childExec, OsFamily.LINUX, null)
                .diagnostics().get(0).notes().get(0).message().toPlainString();
        assertThat(child).hasSize(2_047).endsWith("...").doesNotContain("\uD83D", "\uDE00", "tail");

        final ToolDiagnostic undefined = ToolDiagnostic.of(ToolSeverity.ERROR, "undefined symbol: raw");
        final Invocation symbolInvocation = Invocation.builder(installation())
                .parser((stderr, structured) -> new ParsedToolOutput(List.of(undefined), 0))
                .demangler(symbol -> message)
                .build();
        final ExecResult symbolExec = ExecResults.exited(command(symbolInvocation), 1, "", "");
        final String symbolMessage = ResultDiagnostics.classify(
                symbolInvocation, symbolExec, OsFamily.LINUX, null)
                .diagnostics().get(0).message().toPlainString();
        final String symbol = symbolMessage.substring("linking failed: undefined symbol `".length(),
                symbolMessage.length() - 1);
        assertThat(symbol).hasSize(2_047).endsWith("...").doesNotContain("\uD83D", "\uDE00", "tail");

        final ToolLocation longLocation = ToolLocation.of(
                "a".repeat(100_000), 1, 1, ToolLocation.ColumnKind.BYTE);
        final ToolDiagnostic located = new ToolDiagnostic(
                ToolSeverity.ERROR,
                "root",
                null,
                longLocation,
                List.of(new ToolDiagnostic(ToolSeverity.NOTE, "child", null, longLocation, List.of())));
        final Invocation locationInvocation = invocation(new ParsedToolOutput(List.of(located), 0), false);
        final ExecResult locationExec = ExecResults.exited(command(locationInvocation), 1, "", "");
        final List<String> locationNotes = ResultDiagnostics.classify(
                locationInvocation, locationExec, OsFamily.LINUX, null).diagnostics().get(0).notes()
                .stream().map(note -> note.message().toPlainString()).toList();

        assertThat(locationNotes).allMatch(note -> note.length() <= 2_048);
    }

    @Test
    @DisplayName("a crash result drops ordinary parsed diagnostics but keeps a bounded stderr tail")
    void crashDropsOrdinaryDiagnostics() {
        final Invocation invocation = invocation(new ParsedToolOutput(List.of(
                ToolDiagnostic.of(ToolSeverity.WARNING, "ordinary warning"),
                ToolDiagnostic.of(ToolSeverity.ICE, "compiler crashed"),
                ToolDiagnostic.of(ToolSeverity.ERROR, "ordinary error")), 9), true);
        final ExecResult exec = ExecResults.exited(command(invocation), 1, "", "raw stderr\n");

        final ToolResult.Crashed result = (ToolResult.Crashed) ResultDiagnostics.classify(
                invocation, exec, OsFamily.LINUX, null);

        assertThat(result.diagnostics()).hasSize(1);
        assertThat(result.diagnostics().get(0).code()).isSameAs(ToolchainCodes.TOOL_CRASHED);
        assertThat(result.diagnostics().get(0).notes()).singleElement()
                .satisfies(note -> assertThat(note.message().toPlainString())
                        .isEqualTo("stderr ended with:\nraw stderr"));
    }

    /**
     * Creates one invocation whose parser returns a fixed value.
     *
     * @param output fixed parsed output
     * @param generated generated-code classification flag
     * @return immutable invocation
     */
    @NotNull
    private static Invocation invocation(@NotNull final ParsedToolOutput output, final boolean generated) {
        return Invocation.builder(installation())
                .generatedCode(generated)
                .parser((stderr, structured) -> output)
                .build();
    }

    /**
     * Creates the command corresponding to an invocation fixture.
     *
     * @param invocation source invocation
     * @return immutable process command
     */
    @NotNull
    private static Command command(@NotNull final Invocation invocation) {
        return invocation.tool().command(invocation.arguments());
    }

    /**
     * Creates one generic external-tool installation.
     *
     * @return immutable installation
     */
    @NotNull
    private static ToolInstallation installation() {
        return ToolInstallations.of(
                ToolKind.custom("tool"), ToolVendor.OTHER, Path.of("tool"));
    }
}
