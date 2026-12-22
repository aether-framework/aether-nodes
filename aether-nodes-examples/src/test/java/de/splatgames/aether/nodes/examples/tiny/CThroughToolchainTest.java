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

package de.splatgames.aether.nodes.examples.tiny;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.emit.CodeWriter;
import de.splatgames.aether.nodes.process.exec.Command;
import de.splatgames.aether.nodes.process.exec.Exec;
import de.splatgames.aether.nodes.process.exec.ExecLimits;
import de.splatgames.aether.nodes.process.exec.ExecOutcome;
import de.splatgames.aether.nodes.process.exec.ExecResult;
import de.splatgames.aether.nodes.process.toolchain.ToolInstallation;
import de.splatgames.aether.nodes.process.toolchain.ToolResult;
import de.splatgames.aether.nodes.process.toolchain.ToolchainCodes;
import de.splatgames.aether.nodes.process.toolchain.c.CBuild;
import de.splatgames.aether.nodes.process.toolchain.diagnostic.PresumedNames;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Verifies generated C builds, execution and guest diagnostic mapping with a real compiler.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("toolchain")
class CThroughToolchainTest {

    /**
     * Lists the messages of a compiler run for a failed assertion.
     *
     * @param result compiler result
     * @return one message per line
     */
    @NotNull
    private static String messages(@NotNull final ToolResult result) {
        return result.diagnostics().stream()
                .map(diagnostic -> diagnostic.code() + ": " + diagnostic.message().toPlainString())
                .collect(Collectors.joining("\n"));
    }

    /**
     * Per-test build and output directory removed by JUnit.
     */
    @TempDir
    @NotNull
    Path directory;

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("defined wrapping C builds and runs when a supported C compiler is installed")
    void buildsWrappingSum() {
        assumeSupportedCCompiler();
        final SourceMap sources = SourceMap.create();
        final SourceUnit guest = sources.addRoot(SourceText.of("sum.tiny", "2147483647 + 1"));
        final Path output = this.directory.resolve(executableName("wrapping"));

        final ToolResult result = CThroughToolchain.wrappingSum(guest, sources, output);
        final ToolResult.Succeeded succeeded = assertInstanceOf(
                ToolResult.Succeeded.class, result, () -> messages(result));
        final ExecResult execution = Exec.run(
                Command.of(output.toString()),
                ExecLimits.defaults().withTimeout(Duration.ofSeconds(60)),
                Cancellation.NONE);

        assertAll(
                () -> assertEquals(List.of(), succeeded.diagnostics()),
                () -> assertEquals(List.of(output.toAbsolutePath().normalize()), succeeded.outputs()),
                () -> assertEquals(new ExecOutcome.Exited(0), succeeded.exec().outcome()),
                () -> assertEquals(new ExecOutcome.Exited(0), execution.outcome()),
                // the standard output of a C program has the line ends of the platform
                () -> assertEquals("-2147483648" + System.lineSeparator(),
                        execution.stdout().text(StandardCharsets.UTF_8)),
                () -> assertEquals("", execution.stderr().text(StandardCharsets.UTF_8)));
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("rejected generated C maps its primary label to the complete multiline guest"
            + " when a supported C compiler is installed")
    void mapsRejectedCodeToTheCompleteMultilineGuest() {
        assumeSupportedCCompiler();
        final SourceMap sources = SourceMap.create();
        final SourceUnit guest = sources.addRoot(SourceText.of(
                "rejected.tiny", "first line\nmissing name\nthird line\n"));
        final Span guestSpan = guest.span(0, guest.text().length());
        final Path output = this.directory.resolve("rejected.o");

        final ToolResult result = CThroughToolchain.rejected(guest, sources, output);
        final ToolResult.Failed failed = assertInstanceOf(ToolResult.Failed.class, result);
        assertEquals(1, failed.diagnostics().size(), () -> messages(result));
        final Diagnostic diagnostic = failed.diagnostics().getFirst();
        assertNotNull(diagnostic.anchor(), () -> messages(result));
        final Label anchor = Objects.requireNonNull(diagnostic.anchor());

        assertAll(
                () -> assertEquals(ToolchainCodes.GENERATED_CODE_REJECTED, diagnostic.code()),
                () -> assertEquals(Severity.BUG, diagnostic.severity()),
                () -> assertEquals(guestSpan, anchor.span()),
                () -> assertFalse(Files.exists(output)));
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("rejected generated executable C returns a failure without publishing output"
            + " when a supported C compiler is installed")
    void rejectsGeneratedExecutableCode() {
        assumeSupportedCCompiler();
        final CodeWriter c = CodeWriter.create();
        c.line("int main(void) { return tiny_undeclared; }");
        final Path output = this.directory.resolve(executableName("rejected"));

        final ToolResult result = CThroughToolchain.executable(
                c, PresumedNames.builder().build(), SourceMap.create(), output, Cancellation.NONE);
        final ToolResult.Failed failed = assertInstanceOf(ToolResult.Failed.class, result);

        assertAll(
                () -> assertEquals(1, failed.diagnostics().size(), () -> messages(result)),
                () -> assertEquals(ToolchainCodes.GENERATED_CODE_REJECTED, failed.diagnostics().getFirst().code()),
                () -> assertFalse(Files.exists(output)));
    }

    private static void assumeSupportedCCompiler() {
        final CBuild build = CBuild.detect();
        final ToolInstallation compiler = build.compiler();
        assumeTrue(compiler != null && build.window().check(compiler) == null, "no supported C compiler found");
    }

    /**
     * Adds the executable suffix required by native Windows compiler drivers.
     *
     * @param stem requested output stem
     * @return platform executable file name
     */
    @NotNull
    private static String executableName(@NotNull final String stem) {
        return System.getProperty("os.name", "").startsWith("Windows") ? stem + ".exe" : stem;
    }
}
