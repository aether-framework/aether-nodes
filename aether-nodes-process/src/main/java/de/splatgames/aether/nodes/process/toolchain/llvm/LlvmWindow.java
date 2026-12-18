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

package de.splatgames.aether.nodes.process.toolchain.llvm;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.process.toolchain.ToolInstallation;
import de.splatgames.aether.nodes.process.toolchain.ToolVendor;
import de.splatgames.aether.nodes.process.toolchain.ToolchainCodes;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Describes the LLVM major-version window supported by Aether Nodes.
 *
 * <p>The supported window begins at LLVM 17 and ends at the newest major exercised by the release's toolchain matrix.
 * The strict value rejects versions beyond that tested maximum. {@link #allowUntested()} retains the minimum while
 * admitting newer upstream LLVM versions and Apple clang builds whose corresponding LLVM major is not known. There are
 * accessors rather than public constants because a client class file must not inline a tested maximum that changes
 * between framework releases.
 *
 * <h2>Checking an installation</h2>
 * {@link #check(ToolInstallation)} performs no I/O. It returns an {@code AN0786} diagnostic for an installation outside
 * the selected window and {@code null} for an admitted installation:
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=checkLlvmWindow :
 * final ToolInstallation clang = ToolchainProbe.system().find(ToolKind.CLANG);
 * if (clang == null) {
 *     return "no clang installation";
 * }
 * final Diagnostic problem = LlvmWindow.supported().check(clang);
 * return problem == null
 *         ? "LLVM " + clang.version().llvmMajor().getAsInt() + " is supported"
 *         : problem.message().toPlainString();
 * }
 * <!-- @formatter:on -->
 *
 * <p>A tool without an LLVM identity is rejected even by the untested-allowing window. An Apple clang version without a
 * maintained upstream mapping is admitted only by that window. Diagnostic notes retain the installation path and its
 * complete identifying version line.
 *
 * <h2>Thread safety</h2>
 * Values are immutable and thread-safe. The two configurations are shared values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LlvmTarget
 */
public final class LlvmWindow {

    /**
     * Oldest LLVM major supported by generated textual IR.
     */
    private static final int MINIMUM_MAJOR = 17;

    /**
     * Newest LLVM major exercised by the release toolchain matrix.
     */
    private static final int MAXIMUM_TESTED_MAJOR = 21;

    /**
     * Shared strict supported window.
     */
    @NotNull
    private static final LlvmWindow STRICT = new LlvmWindow(false);

    /**
     * Shared supported window that admits untested newer versions.
     */
    @NotNull
    private static final LlvmWindow UNTESTED = new LlvmWindow(true);

    /**
     * Whether versions above the tested maximum and unknown Apple mappings are admitted.
     */
    private final boolean allowsUntested;

    /**
     * Creates one of the two immutable window configurations.
     *
     * @param allowsUntested whether newer and unmapped Apple versions are admitted
     */
    private LlvmWindow(final boolean allowsUntested) {
        this.allowsUntested = allowsUntested;
    }

    /**
     * Returns the strict supported LLVM window.
     *
     * @return the shared window from 17 through the newest tested major
     */
    @NotNull
    @Contract(pure = true)
    public static LlvmWindow supported() {
        return STRICT;
    }

    /**
     * Returns the oldest admitted LLVM major.
     *
     * @return {@code 17}
     */
    @Contract(pure = true)
    public int minimumMajor() {
        return MINIMUM_MAJOR;
    }

    /**
     * Returns the newest LLVM major exercised by the release toolchain matrix.
     *
     * @return the inclusive tested maximum
     */
    @Contract(pure = true)
    public int maximumTestedMajor() {
        return MAXIMUM_TESTED_MAJOR;
    }

    /**
     * Reports whether untested newer LLVM versions and unmapped Apple clang builds are admitted.
     *
     * @return {@code true} for the value returned by {@link #allowUntested()}
     */
    @Contract(pure = true)
    public boolean allowsUntested() {
        return this.allowsUntested;
    }

    /**
     * Reports whether an upstream LLVM major lies in the selected window.
     *
     * <p>Majors below 17 are always rejected. The strict window also rejects majors above the tested maximum; the
     * untested-allowing window has no upper bound.
     *
     * @param llvmMajor upstream LLVM major, including negative values
     * @return whether the major is admitted
     */
    @Contract(pure = true)
    public boolean contains(final int llvmMajor) {
        return llvmMajor >= this.minimumMajor()
                && (this.allowsUntested || llvmMajor <= this.maximumTestedMajor());
    }

    /**
     * Checks one installation against the selected LLVM window without starting a process.
     *
     * <p>A present upstream major is checked directly. An unmapped Apple clang build is admitted only when untested
     * versions are allowed. Every other tool without a reported LLVM major is rejected. A rejection is {@code AN0786}
     * and includes the installation's path and identifying version line.
     *
     * @param tool installation to check
     * @return an {@code AN0786} diagnostic, or {@code null} when the installation is admitted
     * @throws NullPointerException if {@code tool} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public Diagnostic check(@NotNull final ToolInstallation tool) {
        Objects.requireNonNull(tool, "tool");
        if (tool.version().llvmMajor().isPresent()) {
            final int major = tool.version().llvmMajor().getAsInt();
            if (this.contains(major)) {
                return null;
            }
            return this.unsupported(tool, major);
        }
        if (tool.version().vendor() == ToolVendor.APPLE && this.allowsUntested) {
            return null;
        }
        return this.unsupported(tool, null);
    }

    /**
     * Returns the supported window configured to admit untested newer versions.
     *
     * <p>The minimum remains 17. Calling the method on the returned value is idempotent and returns the same shared
     * instance.
     *
     * @return the shared untested-allowing window
     */
    @NotNull
    @Contract(pure = true)
    public LlvmWindow allowUntested() {
        return UNTESTED;
    }

    /**
     * Compares the selected untested-version policy.
     *
     * @param other candidate value
     * @return {@code true} when both windows admit the same set of versions
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof LlvmWindow window
                && this.allowsUntested == window.allowsUntested;
    }

    /**
     * Hashes the selected untested-version policy.
     *
     * @return a stable structural hash
     */
    @Override
    public int hashCode() {
        return Boolean.hashCode(this.allowsUntested);
    }

    /**
     * Returns the inclusive tested range and optional untested policy.
     *
     * @return {@code LlvmWindow[17..21]} or {@code LlvmWindow[17..21, untested allowed]}
     */
    @NotNull
    @Override
    public String toString() {
        return "LlvmWindow[" + this.minimumMajor() + ".." + this.maximumTestedMajor()
                + (this.allowsUntested ? ", untested allowed]" : "]");
    }

    /**
     * Builds one diagnostic for an installation outside the selected window.
     *
     * @param tool rejected installation
     * @param llvmMajor reported upstream major, or {@code null} when unknown
     * @return immutable {@code AN0786} diagnostic
     */
    @NotNull
    private Diagnostic unsupported(@NotNull final ToolInstallation tool, @Nullable final Integer llvmMajor) {
        Diagnostic.Builder builder = Diagnostic.builder(
                ToolchainCodes.UNSUPPORTED_LLVM_VERSION,
                ToolchainCodes.UNSUPPORTED_LLVM_VERSION.template().bind(
                        Arg.code("tool", tool.kind().programName()),
                        Arg.text("version", tool.version().number()),
                        Arg.number("minimum", this.minimumMajor()),
                        Arg.number("maximum", this.maximumTestedMajor())))
                .note(tool.executable() + ": " + tool.version().versionLine());
        if (llvmMajor != null && llvmMajor > this.maximumTestedMajor()) {
            builder = builder.note("LLVM " + llvmMajor + " is newer than the newest tested version");
        } else if (tool.version().vendor() == ToolVendor.APPLE && llvmMajor != null) {
            builder = builder.note("Apple clang " + tool.version().number() + " is based on LLVM " + llvmMajor);
        } else if (tool.version().vendor() == ToolVendor.APPLE) {
            builder = builder.note("the LLVM version behind this Apple clang build is not known");
        } else if (llvmMajor == null) {
            builder = builder.note(tool.kind().programName() + " does not report an LLVM version");
        }
        return builder.help("select an LLVM installation from " + this.minimumMajor() + " to "
                + this.maximumTestedMajor()).build();
    }
}
