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
import de.splatgames.aether.nodes.emit.CodeWriter;
import de.splatgames.aether.nodes.emit.MappedRegion;
import de.splatgames.aether.nodes.emit.OutputSourceMap;
import de.splatgames.aether.nodes.emit.c.CArithmetic;
import de.splatgames.aether.nodes.emit.c.CAtom;
import de.splatgames.aether.nodes.emit.c.CIntType;
import de.splatgames.aether.nodes.emit.c.CLineDirectives;
import de.splatgames.aether.nodes.emit.c.CPrelude;
import de.splatgames.aether.nodes.process.toolchain.ToolInstallation;
import de.splatgames.aether.nodes.process.toolchain.ToolResult;
import de.splatgames.aether.nodes.process.toolchain.c.CBuild;
import de.splatgames.aether.nodes.process.toolchain.c.CUnit;
import de.splatgames.aether.nodes.process.toolchain.diagnostic.PresumedNames;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;

import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Demonstrates compiling mapped C output through the external C toolchain facade.
 *
 * <p>The methods generate only defined-behavior C with the release safety profile selected by {@link CBuild#detect()}.
 * Generated-code compiler diagnostics are returned as {@link ToolResult} values and retain guest spans through both
 * {@code #line} presumed names and the writer's output source map. A missing compiler returns {@code AN0785}; generated
 * source rejection returns {@code AN0787}; undefined linker symbols retain {@code AN0790}.
 *
 * <h2>Thread safety</h2>
 * The facade is stateless and thread-safe. Each call owns its writer, presumed-name table, private C build directory
 * and compiler process. Calls block until compiler execution and bounded process cleanup complete.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CBuild
 */
public final class CThroughToolchain {

    /**
     * Portable generated translation-unit name used inside the C build's private directory.
     */
    @NotNull
    private static final String GENERATED_FILE_NAME = "program.c";

    /**
     * Prevents construction of the stateless example.
     */
    private CThroughToolchain() {
    }

    // @formatter:off
    // @start region="tinyCThroughToolchain"
    /**
     * Compiles and links one generated C writer to a native executable.
     *
     * <p>The writer's source map is snapshotted once. The C build executes the compiler driver once for both
     * compilation and linking and publishes only the requested output after success.
     *
     * @param c completed generated C writer with no open mapped regions
     * @param names presumed-name associations used by the writer's line directives
     * @param sources source lineage owning every mapped span
     * @param output requested executable path
     * @param cancellation cooperative cancellation token
     * @return settled tool result; success declares exactly the absolute normalized requested output
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if {@code c} still has an open mapped region
     * @throws UncheckedIOException if build directories, generated input or output publication cannot be completed
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation or interruption is observed
     */
    @Blocking
    @NotNull
    static ToolResult executable(@NotNull final CodeWriter c,
            @NotNull final PresumedNames names,
            @NotNull final SourceMap sources,
            @NotNull final Path output,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(c, "c");
        Objects.requireNonNull(names, "names");
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(output, "output");
        Objects.requireNonNull(cancellation, "cancellation");
        final OutputSourceMap sourceMap = c.sourceMap();
        final CUnit unit = new CUnit(
                GENERATED_FILE_NAME, c.toString(), names, sources, sourceMap::originAt);
        return CBuild.detect().executable(unit, output, cancellation);
    }
    // @end
    // @formatter:on

    /**
     * Returns stable cache-key material for the C compiler selected by the build facade.
     *
     * @return the selected installation's content-derived fingerprint, or {@code none} when no compiler is available
     * @throws de.splatgames.aether.nodes.control.CancelledException if the calling thread is interrupted
     */
    @Blocking
    @NotNull
    static String compilerFingerprint() {
        final ToolInstallation compiler = CBuild.detect().compiler();
        return compiler == null ? "none" : compiler.fingerprint();
    }

    /**
     * Builds a native program that prints one defined 32-bit wrapping sum.
     *
     * <p>The generated addition computes {@code 2147483647 + 1} as {@code -2147483648} without signed-overflow
     * undefined behavior. Every generated statement is mapped to the complete {@code guest} span. The method never runs
     * the produced executable.
     *
     * @param guest source unit represented by the generated statements
     * @param sources source lineage containing {@code guest}
     * @param output requested executable path; callers use an {@code .exe} suffix on Windows
     * @return settled build result
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the generated file name collides with the presumed guest name
     * @throws UncheckedIOException if build directories, generated input or output publication cannot be completed
     * @throws de.splatgames.aether.nodes.control.CancelledException if the calling thread is interrupted
     */
    @Blocking
    @NotNull
    public static ToolResult wrappingSum(@NotNull final SourceUnit guest,
            @NotNull final SourceMap sources,
            @NotNull final Path output) {
        Objects.requireNonNull(guest, "guest");
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(output, "output");
        final PresumedNames.Builder names = PresumedNames.builder();
        final String presumedName = names.register(guest);
        final CodeWriter c = CodeWriter.create();
        c.write(CPrelude.standard().text());
        c.line("#include <stdio.h>");
        c.line("int main(void) {").indent();
        c.line(CLineDirectives.directive(1, presumedName));
        try (final MappedRegion _ = c.mapped(guest.span(0, guest.text().length()))) {
            c.line("int32_t a = INT32_C(2147483647);");
            c.line("int32_t b = INT32_C(1);");
            c.line("int32_t t1 = " + CArithmetic.wrappingAdd(
                    CIntType.INT32, CAtom.variable("a"), CAtom.variable("b")) + ";");
            c.line("printf(\"%d\\n\", (int) t1);");
            c.line("return 0;");
        }
        c.dedent().line("}");
        return executable(c, names.build(), sources, output, Cancellation.NONE);
    }

    /**
     * Compiles generated C containing one deliberately undeclared identifier.
     *
     * <p>The build stops after object compilation, so the returned failure comes from generated C rather than linking.
     * Its {@code AN0787} primary label maps to the complete {@code guest} span. No produced code is executed.
     *
     * @param guest source unit represented by the rejected statement
     * @param sources source lineage containing {@code guest}
     * @param output requested object-file path
     * @return settled failed tool result when a compiler is available
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the generated file name collides with the presumed guest name
     * @throws UncheckedIOException if build directories, generated input or output publication cannot be completed
     * @throws de.splatgames.aether.nodes.control.CancelledException if the calling thread is interrupted
     */
    @Blocking
    @NotNull
    public static ToolResult rejected(@NotNull final SourceUnit guest,
            @NotNull final SourceMap sources,
            @NotNull final Path output) {
        Objects.requireNonNull(guest, "guest");
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(output, "output");
        final PresumedNames.Builder names = PresumedNames.builder();
        final String presumedName = names.register(guest);
        final CodeWriter c = CodeWriter.create();
        c.write(CPrelude.standard().text());
        c.line("int generated(void) {").indent();
        c.line(CLineDirectives.directive(1, presumedName));
        try (final MappedRegion _ = c.mapped(guest.span(0, guest.text().length()))) {
            c.line("int32_t t1 = tiny_undeclared;");
        }
        c.line("return (int) t1;");
        c.dedent().line("}");
        final OutputSourceMap sourceMap = c.sourceMap();
        final CUnit unit = new CUnit(
                GENERATED_FILE_NAME, c.toString(), names.build(), sources, sourceMap::originAt);
        return CBuild.detect().object(unit, output, Cancellation.NONE);
    }
}
