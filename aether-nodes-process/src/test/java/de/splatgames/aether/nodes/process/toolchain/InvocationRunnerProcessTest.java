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

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.process.exec.ArgumentFiles;
import de.splatgames.aether.nodes.process.exec.ExecLimits;
import de.splatgames.aether.nodes.process.exec.Stdin;
import de.splatgames.aether.nodes.process.internal.OsFamily;
import de.splatgames.aether.nodes.process.toolchain.diagnostic.DiagnosticParsers;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/**
 * Exercises invocation control flow against bounded POSIX shell children.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("posix")
class InvocationRunnerProcessTest {

    @BeforeEach
    void requirePosixHost() {
        assumeFalse(OsFamily.current().isWindows(), "POSIX shell fixtures are unavailable on Windows");
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("a failing child has its diagnostics parsed in generated-code mode")
    void parsesFailedChild(@NotNull @TempDir final Path temporary) throws IOException {
        final Path program = script(temporary, "fail", """
                printf '%s\n' 'k1:2:3: error: generated failure' >&2
                exit 1
                """);
        final Invocation invocation = Invocation.builder(installation(program))
                .generatedCode(true)
                .parser(DiagnosticParsers.gnuText())
                .build();

        final ToolResult result = InvocationRunner.builder().build().run(invocation);

        assertThat(result).isInstanceOf(ToolResult.Failed.class);
        assertThat(result.diagnostics()).singleElement().satisfies(diagnostic -> {
            assertThat(diagnostic.code()).isSameAs(ToolchainCodes.GENERATED_CODE_REJECTED);
            assertThat(diagnostic.message().toPlainString())
                    .isEqualTo("the backend produced code that `fail` rejected: generated failure");
            assertThat(diagnostic.notes().get(0).message().toPlainString())
                    .isEqualTo("at k1:2:3 of the generated code");
        });
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("declared outputs distinguish successful and missing-output runs")
    void checksDeclaredOutputs(@NotNull @TempDir final Path temporary) throws IOException {
        final Path program = script(temporary, "output", """
                if [ "$1" = touch ]; then
                    : > "$2"
                fi
                exit 0
                """);
        final Path present = temporary.resolve("present.o");
        final Path missing = temporary.resolve("missing.o");
        final Invocation success = Invocation.builder(installation(program))
                .arguments("touch", present.toString())
                .output(present)
                .build();
        final Invocation failure = Invocation.builder(installation(program))
                .arguments("skip", missing.toString())
                .output(missing)
                .build();
        final InvocationRunner runner = InvocationRunner.builder().build();

        final ToolResult successResult = runner.run(success);
        final ToolResult failureResult = runner.run(failure);

        assertThat(successResult).isInstanceOf(ToolResult.Succeeded.class);
        assertThat(((ToolResult.Succeeded) successResult).outputs()).containsExactly(present);
        assertThat(failureResult).isInstanceOf(ToolResult.Failed.class);
        assertThat(failureResult.diagnostics()).singleElement()
                .satisfies(diagnostic -> assertThat(diagnostic.message().toPlainString())
                        .isEqualTo("output exited successfully without producing " + missing));
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("signal termination becomes a crash and preserves declared inputs")
    void classifiesSignalAndPreservesInputs(@NotNull @TempDir final Path temporary) throws IOException {
        final Path program = script(temporary, "signal", "kill -KILL $$\n");
        final Path input = Files.writeString(temporary.resolve("generated.c"), "int x;", StandardCharsets.UTF_8);
        final Path preserved = temporary.resolve("preserved");
        final Invocation invocation = Invocation.builder(installation(program)).input(input).build();

        final ToolResult.Crashed result = (ToolResult.Crashed) InvocationRunner.builder()
                .preserveFailedInputs(preserved)
                .build()
                .run(invocation);

        assertThat(result.preservedInputs()).isDirectory();
        assertThat(result.diagnostics()).singleElement().satisfies(diagnostic -> {
            assertThat(diagnostic.code()).isSameAs(ToolchainCodes.TOOL_CRASHED);
            assertThat(diagnostic.message().toPlainString()).isEqualTo("`signal` crashed: terminated by signal 9");
            assertThat(diagnostic.notes()).extracting(note -> note.message().toPlainString())
                    .contains("inputs preserved at " + result.preservedInputs());
        });
        assertThat(Files.readString(result.preservedInputs().resolve("generated.c"))).isEqualTo("int x;");
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("a compiler crash banner overrides an ordinary exit code")
    void classifiesCrashBanner(@NotNull @TempDir final Path temporary) throws IOException {
        final Path program = script(temporary, "banner", """
                printf '%s\n' 'PLEASE submit a bug report to https://example.invalid/' >&2
                printf '%s\n' 'Stack dump:' >&2
                exit 1
                """);
        final Invocation invocation = Invocation.builder(installation(program)).build();

        final ToolResult result = InvocationRunner.builder().build().run(invocation);

        assertThat(result).isInstanceOf(ToolResult.Crashed.class);
        assertThat(result.diagnostics().get(0).message().toPlainString())
                .isEqualTo("`banner` crashed: PLEASE submit a bug report to https://example.invalid/");
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("an oversized command uses one private response file and removes it after exit")
    void usesAndDeletesResponseFile(@NotNull @TempDir final Path temporary) throws IOException {
        final Path program = script(temporary, "response", """
                printf '%s' "$#" > "$(dirname "$0")/count.txt"
                cp "${1#@}" "$(dirname "$0")/seen.rsp"
                dirname "${1#@}" > "$(dirname "$0")/private.txt"
                """);
        final List<String> arguments = new ArrayList<>();
        for (int index = 0; index < 300; index++) {
            arguments.add(("argument-" + index + "-").repeat(4));
        }
        final Invocation invocation = Invocation.builder(installation(program))
                .arguments(arguments)
                .responseFiles(true)
                .build();

        final ToolResult result = InvocationRunner.builder().build().run(invocation);
        final Path privateDirectory = Path.of(Files.readString(temporary.resolve("private.txt")).strip());

        assertThat(result).isInstanceOf(ToolResult.Succeeded.class);
        assertThat(Files.readString(temporary.resolve("count.txt"))).isEqualTo("1");
        assertThat(Files.readString(temporary.resolve("seen.rsp"), StandardCharsets.UTF_8))
                .isEqualTo(ArgumentFiles.gnuResponseFile(arguments));
        assertThat(privateDirectory).doesNotExist();
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("stdin reaches the tool and the minimal environment fixes the locale")
    void passesStdinAndEnvironment(@NotNull @TempDir final Path temporary) throws IOException {
        final Path program = script(temporary, "stdin-env", """
                cat >&2
                printf 'env.c:1:1: note: %s\n' "$LC_ALL" >&2
                exit 1
                """);
        final Invocation invocation = Invocation.builder(installation(program))
                .stdin(Stdin.utf8("x.c:1:1: error: boom\n"))
                .build();

        final ToolResult result = InvocationRunner.builder().build().run(invocation);

        assertThat(result).isInstanceOf(ToolResult.Failed.class);
        assertThat(result.diagnostics().get(0).message().toPlainString()).isEqualTo("stdin-env: boom");
        assertThat(result.diagnostics().get(0).notes())
                .extracting(note -> note.message().toPlainString())
                .containsExactly("at x.c:1:1", "C (at env.c:1:1)");
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("a vanished executable becomes unavailable")
    void handlesVanishedExecutable(@NotNull @TempDir final Path temporary) throws IOException {
        final Path program = script(temporary, "vanished", "exit 0\n");
        final Invocation invocation = Invocation.builder(installation(program)).build();
        Files.delete(program);

        final ToolResult result = InvocationRunner.builder().build().run(invocation);

        assertThat(result).isInstanceOf(ToolResult.Unavailable.class);
        assertThat(result.diagnostics()).singleElement()
                .satisfies(diagnostic -> assertThat(diagnostic.code()).isSameAs(ToolchainCodes.TOOL_UNAVAILABLE));
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("a child exceeding its timeout is an ordinary timed-out failure")
    void timesOutChild(@NotNull @TempDir final Path temporary) throws IOException {
        final Path program = script(temporary, "timeout", "sleep 30\n");
        final Invocation invocation = Invocation.builder(installation(program)).build();
        final ExecLimits limits = InvocationRunner.defaultLimits()
                .withTimeout(Duration.ofMillis(200))
                .withKillGrace(Duration.ofMillis(100))
                .withKillWait(Duration.ofSeconds(2));

        final ToolResult result = InvocationRunner.builder().limits(limits).build().run(invocation);

        assertThat(result).isInstanceOf(ToolResult.Failed.class);
        assertThat(result.diagnostics()).extracting(Diagnostic::code)
                .contains(de.splatgames.aether.nodes.process.exec.ExecCodes.TIMED_OUT);
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("pre-cancellation starts no child and throws cancellation")
    void observesPreCancellation(@NotNull @TempDir final Path temporary) throws IOException {
        final Path marker = temporary.resolve("started");
        final Path program = script(temporary, "cancel", ": > " + shellQuote(marker.toString()) + "\n");
        final Invocation invocation = Invocation.builder(installation(program)).build();

        try (CancellationSource source = CancellationSource.create()) {
            source.cancel();
            assertThatThrownBy(() -> InvocationRunner.builder().build().run(invocation, source.token()))
                    .isInstanceOf(CancelledException.class);
        }
        assertThat(marker).doesNotExist();
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("cancellation during a child run terminates the child")
    void observesCancellationDuringChildRun(@NotNull @TempDir final Path temporary) throws Exception {
        final Path started = temporary.resolve("started");
        final Path childPid = temporary.resolve("child.pid");
        final Path program = script(temporary, "cancel-running", """
                printf '%%s' "$$" > %s
                : > %s
                sleep 600
                """.formatted(shellQuote(childPid.toString()), shellQuote(started.toString())));
        final Invocation invocation = Invocation.builder(installation(program)).build();
        final AtomicReference<Throwable> workerFailure = new AtomicReference<>();

        try (CancellationSource source = CancellationSource.create()) {
            final Thread canceller = Thread.ofVirtual().start(() -> {
                try {
                    awaitFile(started);
                    source.cancel();
                } catch (final Throwable exception) {
                    workerFailure.set(exception);
                }
            });
            assertThatThrownBy(() -> InvocationRunner.builder().build().run(invocation, source.token()))
                    .isInstanceOf(CancelledException.class);
            canceller.join(TimeUnit.SECONDS.toMillis(60));
            assertThat(canceller.isAlive()).isFalse();
        }

        assertThat(workerFailure.get()).isNull();
        final ProcessHandle child = ProcessHandle.of(Long.parseLong(Files.readString(childPid))).orElse(null);
        if (child != null) {
            assertExited(child);
        }
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("interruption during a child run preserves the flag and removes the response directory")
    void observesInterruptionDuringChildRun(@NotNull @TempDir final Path temporary) throws Exception {
        final Path started = temporary.resolve("started");
        final Path childPid = temporary.resolve("child.pid");
        final Path responseDirectory = temporary.resolve("response-directory");
        // The start marker is written last: an interrupt that arrives earlier could end the script between
        // creating a record file and filling it, and the assertions below would read an empty record.
        final Path program = script(temporary, "interrupt", """
                dirname "${1#@}" > %s
                sleep 600 &
                child=$!
                printf '%%s' "$child" > %s
                : > %s
                wait "$child"
                """.formatted(
                shellQuote(responseDirectory.toString()),
                shellQuote(childPid.toString()),
                shellQuote(started.toString())));
        final List<String> arguments = new ArrayList<>();
        for (int index = 0; index < 300; index++) {
            arguments.add(("argument-" + index + "-").repeat(4));
        }
        final Invocation invocation = Invocation.builder(installation(program))
                .arguments(arguments)
                .responseFiles(true)
                .build();
        final Thread interrupted = Thread.currentThread();
        final AtomicReference<Throwable> workerFailure = new AtomicReference<>();
        final Thread interrupter = Thread.ofVirtual().start(() -> {
            try {
                awaitFile(started);
                interrupted.interrupt();
            } catch (final Throwable exception) {
                workerFailure.set(exception);
            }
        });

        try {
            assertThatThrownBy(() -> InvocationRunner.builder().build().run(invocation))
                    .isInstanceOf(CancelledException.class);
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
        } finally {
            Thread.interrupted();
            interrupter.join(TimeUnit.SECONDS.toMillis(60));
        }

        assertThat(interrupter.isAlive()).isFalse();
        assertThat(workerFailure.get()).isNull();
        final Path privateDirectory = Path.of(Files.readString(responseDirectory).strip());
        assertThat(privateDirectory).doesNotExist();
        final ProcessHandle child = ProcessHandle.of(Long.parseLong(Files.readString(childPid))).orElse(null);
        if (child != null) {
            assertExited(child);
        }
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("runAll stops at the first failure and prepends earlier diagnostics")
    void runsSequentiallyUntilFailure(@NotNull @TempDir final Path temporary) throws IOException {
        final Path first = script(temporary, "first", "printf '%s\\n' 'a.c:1:1: warning: first warning' >&2\n");
        final Path second = script(temporary, "second", """
                printf '%s\n' 'b.c:1:1: error: second failure' >&2
                exit 1
                """);
        final Path marker = temporary.resolve("third-started");
        final Path third = script(temporary, "third", ": > " + shellQuote(marker.toString()) + "\n");
        final List<Invocation> invocations = List.of(
                Invocation.builder(installation(first)).build(),
                Invocation.builder(installation(second)).build(),
                Invocation.builder(installation(third)).build());

        final ToolResult result = InvocationRunner.builder().build().runAll(invocations);

        assertThat(result).isInstanceOf(ToolResult.Failed.class);
        assertThat(result.diagnostics()).extracting(diagnostic -> diagnostic.message().toPlainString())
                .containsExactly("first: first warning", "second: second failure");
        assertThat(marker).doesNotExist();
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("runAll concatenates successful outputs and diagnostics and retains the final execution")
    void combinesSuccessfulRuns(@NotNull @TempDir final Path temporary) throws IOException {
        final Path first = script(temporary, "first-success", """
                : > "$1"
                printf '%s\\n' 'a.c:1:1: warning: first warning' >&2
                """);
        final Path second = script(temporary, "second-success", """
                : > "$1"
                printf '%s\\n' 'b.c:1:1: warning: second warning' >&2
                """);
        final Path firstOutput = temporary.resolve("first.o");
        final Path secondOutput = temporary.resolve("second.o");
        final Invocation firstInvocation = Invocation.builder(installation(first))
                .arguments(firstOutput.toString())
                .output(firstOutput)
                .build();
        final Invocation secondInvocation = Invocation.builder(installation(second))
                .arguments(secondOutput.toString())
                .output(secondOutput)
                .build();

        final ToolResult.Succeeded result = (ToolResult.Succeeded) InvocationRunner.builder().build()
                .runAll(List.of(firstInvocation, secondInvocation));

        assertThat(result.outputs()).containsExactly(firstOutput, secondOutput);
        assertThat(result.diagnostics()).extracting(diagnostic -> diagnostic.message().toPlainString())
                .containsExactly("first-success: first warning", "second-success: second warning");
        assertThat(result.exec().command().program()).isEqualTo(second.toString());
    }

    @Test
    @DisplayName("runAll rejects empty and null invocation sequences")
    void rejectsInvalidRunAllInputs() {
        final InvocationRunner runner = InvocationRunner.builder().build();
        final List<Invocation> nullElement = new ArrayList<>();
        nullElement.add(null);

        assertThatThrownBy(() -> runner.runAll(List.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> runner.runAll(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> runner.runAll(nullElement)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("runAll prepends prior diagnostics to crashes and unavailable tools")
    void prependsDiagnosticsToEveryNonSuccess(@NotNull @TempDir final Path temporary) throws IOException {
        final Path success = script(temporary, "prior", "printf '%s\\n' 'a.c:1:1: warning: prior warning' >&2\n");
        final Path crash = script(temporary, "crash-after-prior", "kill -KILL $$\n");
        final Path vanished = script(temporary, "vanished-after-prior", "exit 0\n");
        final Invocation first = Invocation.builder(installation(success)).build();
        final Invocation crashing = Invocation.builder(installation(crash)).build();
        final Invocation unavailable = Invocation.builder(installation(vanished)).build();
        Files.delete(vanished);
        final InvocationRunner runner = InvocationRunner.builder().build();

        final ToolResult crashed = runner.runAll(List.of(first, crashing));
        final ToolResult unavailableResult = runner.runAll(List.of(first, unavailable));

        assertThat(crashed).isInstanceOf(ToolResult.Crashed.class);
        assertThat(crashed.diagnostics()).extracting(diagnostic -> diagnostic.message().toPlainString())
                .startsWith("prior: prior warning");
        assertThat(unavailableResult).isInstanceOf(ToolResult.Unavailable.class);
        assertThat(unavailableResult.diagnostics()).extracting(diagnostic -> diagnostic.message().toPlainString())
                .startsWith("prior: prior warning");
    }

    @Test
    @DisplayName("runner accessors expose defaults and normalise preservation storage")
    void exposesConfiguration(@NotNull @TempDir final Path temporary) {
        final Path preservation = temporary.resolve("preservation");
        final InvocationRunner runner = InvocationRunner.builder().preserveFailedInputs(preservation).build();

        assertThat(InvocationRunner.DEFAULT_TIMEOUT).isEqualTo(Duration.ofMinutes(10));
        assertThat(InvocationRunner.defaultLimits().timeout()).isEqualTo(InvocationRunner.DEFAULT_TIMEOUT);
        assertThat(runner.limits()).isEqualTo(InvocationRunner.defaultLimits());
        assertThat(runner.preservedInputsDirectory()).isEqualTo(preservation.toAbsolutePath().normalize());
        assertThat(runner).hasToString("InvocationRunner[timeout=600 s, preserve=true]");
        assertThatThrownBy(() -> InvocationRunner.builder().limits(null)).isInstanceOf(NullPointerException.class);
    }

    /**
     * Polls one test-owned child until it exits and forcibly removes it if the assertion fails.
     *
     * @param child process created by the current test fixture
     */
    private static void assertExited(@NotNull final ProcessHandle child) {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        boolean exited = !child.isAlive();
        try {
            while (!exited && System.nanoTime() < deadline) {
                Thread.onSpinWait();
                exited = !child.isAlive();
            }
        } finally {
            if (!exited && child.isAlive()) {
                child.destroyForcibly();
            }
        }
        assertThat(exited).as("runner did not terminate child " + child.pid()).isTrue();
    }

    /**
     * Waits for one child-created marker without leaving a test thread unbounded.
     *
     * @param file expected marker
     * @throws AssertionError if the child does not create the marker within sixty seconds
     */
    private static void awaitFile(@NotNull final Path file) {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (!Files.exists(file)) {
            if (System.nanoTime() >= deadline) {
                throw new AssertionError("child did not create marker: " + file);
            }
            Thread.onSpinWait();
        }
    }

    /**
     * Writes an executable POSIX shell fixture.
     *
     * @param directory test-owned directory
     * @param name script file name
     * @param body shell body after the shebang
     * @return executable script path
     * @throws IOException if writing or setting permissions fails
     */
    @NotNull
    private static Path script(@NotNull final Path directory,
            @NotNull final String name,
            @NotNull final String body) throws IOException {
        final Path script = Files.writeString(
                directory.resolve(name), "#!/bin/sh\n" + body, StandardCharsets.UTF_8);
        final Set<PosixFilePermission> permissions = EnumSet.of(
                PosixFilePermission.OWNER_READ,
                PosixFilePermission.OWNER_WRITE,
                PosixFilePermission.OWNER_EXECUTE,
                PosixFilePermission.GROUP_READ,
                PosixFilePermission.GROUP_EXECUTE,
                PosixFilePermission.OTHERS_READ,
                PosixFilePermission.OTHERS_EXECUTE);
        Files.setPosixFilePermissions(script, permissions);
        return script;
    }

    /**
     * Creates a custom-tool fixture for one executable script.
     *
     * @param program executable script
     * @return immutable installation
     */
    @NotNull
    private static ToolInstallation installation(@NotNull final Path program) {
        return ToolInstallations.of(
                ToolKind.custom(program.getFileName().toString()), ToolVendor.OTHER, program);
    }

    /**
     * Quotes a path as one POSIX shell word.
     *
     * @param text path text
     * @return single-quoted shell word
     */
    @NotNull
    private static String shellQuote(@NotNull final String text) {
        return "'" + text.replace("'", "'\\''") + "'";
    }
}
