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

package de.splatgames.aether.nodes.process.toolchain.c;

import de.splatgames.aether.nodes.process.toolchain.Invocation;
import de.splatgames.aether.nodes.process.toolchain.ToolInstallation;
import de.splatgames.aether.nodes.process.toolchain.diagnostic.DiagnosticParsers;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Defines the safety, optimisation and diagnostic flags used for generated C.
 *
 * <h2>Safety guarantees</h2>
 * Both profiles request wrapping signed arithmetic, disable type-based aliasing assumptions and retain null checks.
 * They also make implicit function declarations, incompatible pointer assignments and integer conversions hard
 * errors. A caller must not add {@code -w}: gcc and clang can use it to disable those explicit {@code -Werror=} guards.
 *
 * <p>The release profile uses {@code -O2}. The debug profile uses {@code -O0}, includes debug information and
 * requests undefined-behaviour sanitizer traps without a runtime library. Triggering undefined behaviour therefore
 * terminates the program with a trap, such as {@code SIGILL} on POSIX. The exact flag spelling is selected for clang or
 * gcc. These
 * guarantees are established for gcc and clang; an open custom driver receives gcc-compatible spellings unchecked.
 *
 * <h2>Building a custom invocation</h2>
 * The profile arguments precede operation-specific compiler arguments. Diagnostic-format arguments are always last in
 * the returned list and continue to match the installation's parser:
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=profileArguments :
 * final List<String> arguments = new ArrayList<>(
 *         CSafetyProfile.debug().withDialect(CDialect.C17).arguments(compiler));
 * arguments.addAll(List.of("-c", source.toString(), "-o", object.toString()));
 * return Invocation.builder(compiler)
 *         .arguments(arguments)
 *         .input(source)
 *         .output(object)
 *         .generatedCode(true)
 *         .build();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Reproducible paths</h2>
 * Public prefix maps are stored as {@code from=to} pairs and appended in call order. Neither side can contain
 * {@code =}, NUL or a line break, and the source side cannot be empty. {@link CBuild} maps its private build directory
 * after caller mappings. For a clang directory containing {@code =}, it uses clang's fixed compilation-directory flag
 * because that spelling is ambiguous in a prefix-map option.
 *
 * <h2>Thread safety</h2>
 * Values are immutable and thread-safe. Copy methods snapshot their state; the two default profiles are shared values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CBuild#withProfile(CSafetyProfile)
 * @see Invocation
 */
public final class CSafetyProfile {

    /**
     * Shared optimized C11 profile.
     */
    @NotNull
    private static final CSafetyProfile RELEASE = new CSafetyProfile(CDialect.C11, true, List.of());

    /**
     * Shared debug C11 profile.
     */
    @NotNull
    private static final CSafetyProfile DEBUG = new CSafetyProfile(CDialect.C11, false, List.of());

    /**
     * Selected ISO C revision.
     */
    @NotNull
    private final CDialect dialect;

    /**
     * Whether release optimisation is enabled.
     */
    private final boolean optimized;

    /**
     * Ordered source-to-replacement path pairs.
     */
    @NotNull
    private final @Unmodifiable List<String> filePrefixMaps;

    /**
     * Creates one immutable profile snapshot.
     *
     * @param dialect selected ISO C revision
     * @param optimized whether release optimisation is enabled
     * @param filePrefixMaps ordered validated map pairs
     */
    private CSafetyProfile(@NotNull final CDialect dialect,
            final boolean optimized,
            @NotNull final List<String> filePrefixMaps) {
        this.dialect = dialect;
        this.optimized = optimized;
        this.filePrefixMaps = List.copyOf(filePrefixMaps);
    }

    /**
     * Returns the shared optimized C11 profile.
     *
     * @return the release profile
     */
    @NotNull
    @Contract(pure = true)
    public static CSafetyProfile release() {
        return RELEASE;
    }

    /**
     * Returns the shared non-optimized C11 profile with debug information and trapping undefined behaviour.
     *
     * @return the debug profile
     */
    @NotNull
    @Contract(pure = true)
    public static CSafetyProfile debug() {
        return DEBUG;
    }

    /**
     * Returns the ISO C revision requested from the driver.
     *
     * @return selected dialect
     */
    @NotNull
    @Contract(pure = true)
    public CDialect dialect() {
        return this.dialect;
    }

    /**
     * Reports whether the profile selects release optimisation.
     *
     * @return {@code true} for a release-derived profile and {@code false} for a debug-derived profile
     */
    @Contract(pure = true)
    public boolean optimized() {
        return this.optimized;
    }

    /**
     * Returns source-to-replacement path pairs in append order.
     *
     * @return immutable {@code from=to} strings without the compiler option prefix
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<String> filePrefixMaps() {
        return this.filePrefixMaps;
    }

    /**
     * Returns a copy selecting another ISO C revision.
     *
     * @param dialect selected dialect
     * @return a new profile retaining mode and prefix maps
     * @throws NullPointerException if {@code dialect} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public CSafetyProfile withDialect(@NotNull final CDialect dialect) {
        return new CSafetyProfile(Objects.requireNonNull(dialect, "dialect"), this.optimized, this.filePrefixMaps);
    }

    /**
     * Returns a copy appending one debug-path prefix map.
     *
     * <p>The source path uses {@link Path#toString()} without normalization. The replacement may be empty. Both values
     * reject {@code =}, NUL and line breaks because compiler option parsing cannot represent them unambiguously.
     *
     * @param from non-empty source path spelling
     * @param to replacement spelling, possibly empty
     * @return a new profile with the map after all existing maps
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code from} is empty, or either spelling contains {@code =}, NUL, line feed
     *         or carriage return
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public CSafetyProfile withFilePrefixMap(@NotNull final Path from, @NotNull final String to) {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        final String source = from.toString();
        if (source.isEmpty()) {
            throw new IllegalArgumentException("from must not be empty");
        }
        requireMapPart("from", source);
        requireMapPart("to", to);
        final List<String> maps = new ArrayList<>(this.filePrefixMaps.size() + 1);
        maps.addAll(this.filePrefixMaps);
        maps.add(source + '=' + to);
        return new CSafetyProfile(this.dialect, this.optimized, maps);
    }

    /**
     * Returns a copy appending a private-directory prefix map.
     *
     * <p>The directory originates from the platform temporary-directory provider rather than caller input. Its spelling
     * may contain a delimiter that the public copy method rejects, yet it must still be passed through to prevent the
     * private path from entering debug information.
     *
     * @param from private non-empty source path spelling
     * @param to replacement spelling
     * @return a new profile with the private map after all existing maps
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code from} is empty
     */
    @NotNull
    CSafetyProfile withPrivateFilePrefixMap(@NotNull final Path from, @NotNull final String to) {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        final String source = from.toString();
        if (source.isEmpty()) {
            throw new IllegalArgumentException("from must not be empty");
        }
        final List<String> maps = new ArrayList<>(this.filePrefixMaps.size() + 1);
        maps.addAll(this.filePrefixMaps);
        maps.add(source + '=' + to);
        return new CSafetyProfile(this.dialect, this.optimized, maps);
    }

    /**
     * Returns the complete fixed profile arguments for one C compiler installation.
     *
     * <p>Arguments occur in this order: dialect, defined-behaviour baseline, warning-to-error guards, release or debug
     * mode, prefix maps, and diagnostic-format selection. The returned list is immutable and never contains {@code -w}.
     *
     * @param compiler gcc-compatible or clang-compatible C compiler installation
     * @return immutable arguments in command order
     * @throws NullPointerException if {@code compiler} is {@code null}
     * @throws IllegalArgumentException if the installation is a known non-C driver or clang-cl
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<String> arguments(@NotNull final ToolInstallation compiler) {
        Objects.requireNonNull(compiler, "compiler");
        if (!CCompilers.isCCompiler(compiler)) {
            throw new IllegalArgumentException(compiler.kind().programName() + " is not a C compiler driver");
        }
        final List<String> arguments = new ArrayList<>(16 + this.filePrefixMaps.size());
        arguments.add(this.dialect.argument());
        arguments.add("-fwrapv");
        arguments.add("-fno-strict-aliasing");
        arguments.add("-fno-delete-null-pointer-checks");
        arguments.add("-Werror=implicit-function-declaration");
        arguments.add("-Werror=incompatible-pointer-types");
        arguments.add("-Werror=int-conversion");
        if (this.optimized) {
            arguments.add("-O2");
        } else {
            arguments.add("-O0");
            arguments.add("-g");
            arguments.add("-fsanitize=undefined");
            arguments.add(CCompilers.isClangFamily(compiler)
                    ? "-fsanitize-trap=undefined"
                    : "-fsanitize-undefined-trap-on-error");
        }
        for (final String map : this.filePrefixMaps) {
            arguments.add("-ffile-prefix-map=" + map);
        }
        arguments.addAll(DiagnosticParsers.diagnosticArguments(compiler));
        return List.copyOf(arguments);
    }

    /**
     * Compares dialect, mode and ordered prefix maps.
     *
     * @param other candidate value
     * @return {@code true} when both profiles produce the same profile arguments for one compiler family
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof CSafetyProfile profile
                && this.dialect == profile.dialect
                && this.optimized == profile.optimized
                && this.filePrefixMaps.equals(profile.filePrefixMaps);
    }

    /**
     * Hashes dialect name, mode and ordered prefix maps without enum identity.
     *
     * @return stable structural hash
     */
    @Override
    public int hashCode() {
        return 31 * (31 * this.dialect.name().hashCode() + (this.optimized ? 1 : 0))
                + this.filePrefixMaps.hashCode();
    }

    /**
     * Returns a bounded summary of mode, dialect and prefix-map count.
     *
     * @return text such as {@code CSafetyProfile[release, C11, 0 prefix maps]}
     */
    @NotNull
    @Override
    public String toString() {
        return "CSafetyProfile[" + (this.optimized ? "release" : "debug") + ", " + this.dialect + ", "
                + this.filePrefixMaps.size() + " prefix maps]";
    }

    /**
     * Rejects delimiters and line-breaking characters unsupported by the compiler option shape.
     *
     * @param name public parameter name
     * @param value map-part spelling
     * @throws IllegalArgumentException if the value contains a forbidden character
     */
    private static void requireMapPart(@NotNull final String name, @NotNull final String value) {
        if (value.indexOf('=') >= 0 || value.indexOf('\0') >= 0
                || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) {
            throw new IllegalArgumentException(name + " contains a character that cannot appear in a file prefix map");
        }
    }
}
