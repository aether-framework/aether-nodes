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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;
import java.util.OptionalInt;

/**
 * Describes the numeric identity reported by one external tool.
 *
 * <p>{@link #major()}, {@link #minor()} and {@link #patch()} preserve up to three reported components. Omitted
 * components are zero. {@link #llvmMajor()} is present for upstream LLVM numbering and for Apple builds with an exact
 * maintained mapping. The identifying {@link #versionLine()} and distributor {@link #vendorLabel()} are bounded to
 * {@link #MAX_LINE} UTF-16 units and never contain a line terminator. Values are immutable and thread-safe.
 *
 * @param vendor version-number authority
 * @param vendorLabel trimmed distributor label, possibly empty
 * @param major first numeric component
 * @param minor second numeric component, or zero when absent
 * @param patch third numeric component, or zero when absent
 * @param llvmMajor upstream LLVM major when known
 * @param versionLine trimmed identifying output line
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ToolVendor
 */
public record ToolVersion(@NotNull ToolVendor vendor,
        @NotNull String vendorLabel,
        @Range(from = 0, to = 999_999_999) int major,
        @Range(from = 0, to = 999_999_999) int minor,
        @Range(from = 0, to = 999_999_999) int patch,
        @NotNull OptionalInt llvmMajor,
        @NotNull String versionLine) {

    /**
     * Maximum vendor-label and identifying-line length in UTF-16 units.
     */
    public static final int MAX_LINE = 256;

    /**
     * Maximum prefix length inspected by {@link #parse(ToolKind, String)} in UTF-16 units.
     */
    public static final int MAX_OUTPUT = 65_536;

    /**
     * Validates bounded, single-line version components.
     *
     * @throws NullPointerException if {@code vendor}, {@code vendorLabel}, {@code llvmMajor}, or {@code versionLine} is
     *         {@code null}
     * @throws IllegalArgumentException if a number is negative, text exceeds {@link #MAX_LINE}, text contains a line
     *         terminator, or a present LLVM major is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ToolVersion {
        Objects.requireNonNull(vendor, "vendor");
        Objects.requireNonNull(vendorLabel, "vendorLabel");
        Objects.requireNonNull(llvmMajor, "llvmMajor");
        Objects.requireNonNull(versionLine, "versionLine");
        requireNonNegative("major", major);
        requireNonNegative("minor", minor);
        requireNonNegative("patch", patch);
        if (vendorLabel.length() > MAX_LINE || containsLineBreak(vendorLabel)) {
            throw new IllegalArgumentException("vendorLabel must be a single line of at most " + MAX_LINE + " units");
        }
        if (versionLine.length() > MAX_LINE || containsLineBreak(versionLine)) {
            throw new IllegalArgumentException("versionLine must be a single line of at most " + MAX_LINE + " units");
        }
        if (llvmMajor.isPresent() && llvmMajor.getAsInt() < 0) {
            throw new IllegalArgumentException("llvmMajor must not be negative: " + llvmMajor.getAsInt());
        }
    }

    /**
     * Parses the combined stdout and stderr of the version command for one kind.
     *
     * <p>Lines are considered in output order. The first identifying line for the requested kind wins. Unrecognised or
     * mismatched output returns {@code null}; malformed text never throws. Parsing inspects only the first
     * {@link #MAX_OUTPUT} UTF-16 units, so an identifying line after that prefix is ignored. A custom kind takes the
     * first standalone numeric version token from its first non-blank line; digits embedded in its tool name do not
     * identify a version. Within that bound the operation is linear and does not retain the input.
     *
     * @param kind expected external-tool kind
     * @param output version-command stdout followed by a line feed and stderr
     * @return the parsed version, or {@code null} when no line identifies {@code kind}
     * @throws NullPointerException if {@code kind} or {@code output} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static ToolVersion parse(@NotNull final ToolKind kind, @NotNull final String output) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(output, "output");
        return VersionOutput.parse(kind, output).version();
    }

    /**
     * Formats exactly three decimal version components.
     *
     * @return text in {@code major.minor.patch} form
     */
    @NotNull
    @Contract(pure = true)
    public String number() {
        return this.major + "." + this.minor + "." + this.patch;
    }

    /**
     * Rejects a negative numeric component while leaving non-negative synthetic test values constructible.
     *
     * @param name component name
     * @param value candidate value
     * @throws IllegalArgumentException if {@code value} is negative
     */
    private static void requireNonNegative(@NotNull final String name, final int value) {
        if (value < 0) {
            throw new IllegalArgumentException(name + " must not be negative: " + value);
        }
    }

    /**
     * Reports whether bounded version text contains a line terminator.
     *
     * @param value candidate text
     * @return {@code true} for a carriage return or line feed
     */
    @Contract(pure = true)
    private static boolean containsLineBreak(@NotNull final String value) {
        return value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0;
    }
}
