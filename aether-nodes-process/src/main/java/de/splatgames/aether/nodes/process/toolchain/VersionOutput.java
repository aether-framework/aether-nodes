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

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses version identity, target and registered-target facts from bounded command output.
 *
 * <p>The parser works line by line so stdout and stderr placement does not affect recognition. Its version grammars use
 * fixed-prefix scans rather than backtracking regular expressions. It retains only bounded values needed by discovery
 * and exposes the matched compiler identity for choosing feature probes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class VersionOutput {

    /**
     * Apple clang build family embedded after the displayed version.
     */
    @NotNull
    private static final Pattern APPLE_BUILD = Pattern.compile("\\(clang-(\\d{1,9})(?!\\d)");

    /**
     * C compiler target line.
     */
    @NotNull
    private static final Pattern TARGET = Pattern.compile("^\\s*Target:\\s*(\\S+)");

    /**
     * LLVM backend default target line.
     */
    @NotNull
    private static final Pattern DEFAULT_TARGET = Pattern.compile("^\\s*Default target:\\s*(\\S+)");

    /**
     * Header preceding LLVM's registered-target list.
     */
    @NotNull
    private static final Pattern REGISTERED_TARGETS = Pattern.compile("^\\s*Registered Targets:\\s*$");

    /**
     * WebAssembly backend entry under the registered-target header.
     */
    @NotNull
    private static final Pattern WASM32 = Pattern.compile("^\\s+wasm32\\s+-");

    /**
     * Parsed requested version, or absent for a rejected identity.
     */
    @Nullable
    private final ToolVersion version;

    /**
     * Identity grammar that produced the version or explained a C-compiler mismatch.
     */
    @NotNull
    private final Identity identity;

    /**
     * Default target when this tool family reports one.
     */
    @Nullable
    private final String defaultTarget;

    /**
     * Whether an LLC registered-target list includes wasm32.
     */
    private final boolean wasm32;

    /**
     * Creates one immutable parse result.
     *
     * @param version parsed version or {@code null}
     * @param identity matched identity grammar
     * @param defaultTarget parsed default target or {@code null}
     * @param wasm32 whether wasm32 was registered
     */
    private VersionOutput(@Nullable final ToolVersion version,
            @NotNull final Identity identity,
            @Nullable final String defaultTarget,
            final boolean wasm32) {
        this.version = version;
        this.identity = identity;
        this.defaultTarget = defaultTarget;
        this.wasm32 = wasm32;
    }

    /**
     * Parses every line needed for one requested kind.
     *
     * <p>Only the first {@link ToolVersion#MAX_OUTPUT} UTF-16 units are inspected. The bounded prefix prevents a caller
     * of the public parser from turning malformed output into unbounded work.
     *
     * @param kind expected tool identity
     * @param output combined stdout and stderr
     * @return an immutable parse result
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    static VersionOutput parse(@NotNull final ToolKind kind, @NotNull final String output) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(output, "output");
        final String bounded = output.length() <= ToolVersion.MAX_OUTPUT
                ? output
                : output.substring(0, ToolVersion.MAX_OUTPUT);
        final List<String> lines = lines(bounded);
        Match selected = null;
        boolean sawClang = false;
        boolean sawGcc = false;
        boolean inRegisteredTargets = false;
        boolean wasm32 = false;
        String defaultTarget = null;

        if (kind.family() == ToolKind.Family.CUSTOM) {
            selected = firstGeneric(lines);
        }

        for (final String line : lines) {
            if (isCompilerKind(kind)) {
                final Match clang = clang(line);
                final Match appleLlvm = appleLlvm(line);
                final Match gcc = gcc(line);
                sawClang |= clang != null || appleLlvm != null;
                sawGcc |= gcc != null || gccReport(line);
                if (selected == null && kind.family() != ToolKind.Family.CUSTOM) {
                    selected = compilerMatch(kind, clang, appleLlvm, gcc);
                }
            } else if (selected == null && kind.family() != ToolKind.Family.CUSTOM) {
                selected = otherMatch(kind, line);
            }
            if (defaultTarget == null) {
                defaultTarget = targetFor(kind, line);
            }
            if (REGISTERED_TARGETS.matcher(line).matches()) {
                inRegisteredTargets = true;
            } else if (inRegisteredTargets && WASM32.matcher(line).find()) {
                wasm32 = true;
            }
        }

        if (selected == null) {
            final Identity mismatch = mismatchIdentity(kind, sawClang, sawGcc);
            return new VersionOutput(null, mismatch, defaultTarget, wasm32);
        }
        final ToolVersion version = selected.toVersion();
        return new VersionOutput(version, selected.identity(), defaultTarget, wasm32);
    }

    /**
     * Returns the requested kind's parsed version.
     *
     * @return the version, or {@code null} when the output is unrecognised or reports another compiler family
     */
    @Nullable
    @Contract(pure = true)
    ToolVersion version() {
        return this.version;
    }

    /**
     * Returns the compiler grammar that matched or explained rejection.
     *
     * @return parsed identity
     */
    @NotNull
    @Contract(pure = true)
    Identity identity() {
        return this.identity;
    }

    /**
     * Returns the parsed compiler or LLVM backend target.
     *
     * @return the bounded target, or {@code null} when the family does not report one
     */
    @Nullable
    @Contract(pure = true)
    String defaultTarget() {
        return this.defaultTarget;
    }

    /**
     * Reports whether an LLVM static compiler listed its wasm32 backend.
     *
     * @return {@code true} after a matching entry under {@code Registered Targets}
     */
    @Contract(pure = true)
    boolean wasm32() {
        return this.wasm32;
    }

    /**
     * Reports whether the requested kind needs C-compiler identity grammars.
     *
     * @param kind requested kind
     * @return {@code true} for clang, clang-cl, gcc and cc
     */
    @Contract(pure = true)
    private static boolean isCompilerKind(@NotNull final ToolKind kind) {
        return kind == ToolKind.CLANG || kind == ToolKind.CLANG_CL || kind == ToolKind.GCC || kind == ToolKind.CC;
    }

    /**
     * Selects C-compiler parser priority for one requested kind.
     *
     * @param kind expected kind
     * @param clang parsed clang line
     * @param appleLlvm parsed old Apple LLVM line
     * @param gcc parsed GCC verbose line
     * @return the matching identity, or {@code null}
     */
    @Nullable
    private static Match compilerMatch(@NotNull final ToolKind kind,
            @Nullable final Match clang,
            @Nullable final Match appleLlvm,
            @Nullable final Match gcc) {
        if (kind == ToolKind.CLANG || kind == ToolKind.CLANG_CL) {
            return first(clang, appleLlvm);
        }
        if (kind == ToolKind.GCC) {
            return gcc;
        }
        return first(gcc, clang, appleLlvm);
    }

    /**
     * Selects a non-C-compiler grammar for one requested kind.
     *
     * @param kind expected kind
     * @param line current line
     * @return matching identity, or {@code null}
     */
    @Nullable
    private static Match otherMatch(@NotNull final ToolKind kind, @NotNull final String line) {
        if (kind == ToolKind.LLC || kind == ToolKind.OPT || kind == ToolKind.LLVM_AS || kind == ToolKind.LLVM_AR) {
            return labelled(line, "LLVM version ", ToolVendor.UPSTREAM_LLVM, Identity.OTHER);
        }
        if (kind == ToolKind.LLD || kind == ToolKind.WASM_LD) {
            return labelled(line, "LLD ", ToolVendor.UPSTREAM_LLVM, Identity.OTHER);
        }
        if (kind == ToolKind.AR) {
            return first(gnuAr(line), labelled(line, "LLVM version ", ToolVendor.UPSTREAM_LLVM, Identity.OTHER));
        }
        if (kind == ToolKind.WASM_OPT) {
            return exact(line, "wasm-opt version ", ToolVendor.BINARYEN, Identity.OTHER, "");
        }
        if (kind == ToolKind.WASM_TOOLS) {
            return exact(line, "wasm-tools ", ToolVendor.OTHER, Identity.OTHER, "");
        }
        return null;
    }

    /**
     * Parses one ordinary clang version line.
     *
     * @param line current line
     * @return parsed match, or {@code null}
     */
    @Nullable
    private static Match clang(@NotNull final String line) {
        return labelled(line, "clang version ", ToolVendor.UPSTREAM_LLVM, Identity.CLANG);
    }

    /**
     * Parses one older Apple LLVM version line.
     *
     * @param line current line
     * @return parsed match, or {@code null}
     */
    @Nullable
    private static Match appleLlvm(@NotNull final String line) {
        return exact(line, "Apple LLVM version ", ToolVendor.APPLE, Identity.CLANG, "Apple");
    }

    /**
     * Parses one GCC verbose version line.
     *
     * @param line current line
     * @return parsed match, or {@code null}
     */
    @Nullable
    private static Match gcc(@NotNull final String line) {
        final int start = skipWhitespace(line, 0);
        if (!line.startsWith("gcc version ", start)) {
            return null;
        }
        final VersionNumbers numbers = versionAt(line, start + "gcc version ".length());
        return numbers == null
                ? null
                : new Match(
                        ToolVendor.GNU,
                        parenthesised(line, numbers.end()),
                        numbers.major(),
                        numbers.minor(),
                        numbers.patch(),
                        line,
                        truncate(line.trim()),
                        Identity.GNU);
    }

    /**
     * Recognises standard GCC {@code --version} output for clang-family mismatch reporting.
     *
     * @param line current line
     * @return {@code true} when the line begins with a standalone {@code gcc} program name
     */
    @Contract(pure = true)
    private static boolean gccReport(@NotNull final String line) {
        final int start = skipWhitespace(line, 0);
        final int end = start + 3;
        return line.startsWith("gcc", start) && (end == line.length() || !isWordCharacter(line.charAt(end)));
    }

    /**
     * Parses a GNU ar version line with optional distributor suffixes.
     *
     * @param line current line
     * @return parsed match, or {@code null}
     */
    @Nullable
    private static Match gnuAr(@NotNull final String line) {
        final int start = skipWhitespace(line, 0);
        final String header = "GNU ar";
        final int headerEnd = start + header.length();
        if (!line.startsWith(header, start) || headerEnd < line.length() && isWordCharacter(line.charAt(headerEnd))) {
            return null;
        }
        final VersionNumbers numbers = firstVersion(line, headerEnd);
        return numbers == null
                ? null
                : new Match(
                        ToolVendor.GNU,
                        parenthesised(line, 0),
                        numbers.major(),
                        numbers.minor(),
                        numbers.patch(),
                        line,
                        truncate(line.trim()),
                        Identity.OTHER);
    }

    /**
     * Parses an exact, whitespace-prefixed tool banner.
     *
     * @param line current line
     * @param header required banner prefix
     * @param vendor fixed version vendor
     * @param identity feature-probe identity
     * @param label fixed label
     * @return parsed match, or {@code null}
     */
    @Nullable
    private static Match exact(@NotNull final String line,
            @NotNull final String header,
            @NotNull final ToolVendor vendor,
            @NotNull final Identity identity,
            @NotNull final String label) {
        final int start = skipWhitespace(line, 0);
        if (!line.startsWith(header, start)) {
            return null;
        }
        final VersionNumbers numbers = versionAt(line, start + header.length());
        return numbers == null
                ? null
                : new Match(
                        vendor,
                        label,
                        numbers.major(),
                        numbers.minor(),
                        numbers.patch(),
                        line,
                        truncate(line.trim()),
                        identity);
    }

    /**
     * Parses a distributor-labelled banner whose label has conservative plain-text punctuation.
     *
     * @param line current line
     * @param marker literal text immediately before the major version
     * @param defaultVendor vendor used unless the label is exactly {@code Apple}
     * @param identity feature-probe identity
     * @return parsed match, or {@code null}
     */
    @Nullable
    private static Match labelled(@NotNull final String line,
            @NotNull final String marker,
            @NotNull final ToolVendor defaultVendor,
            @NotNull final Identity identity) {
        final int start = skipWhitespace(line, 0);
        int markerIndex = line.indexOf(marker, start);
        while (markerIndex >= 0) {
            final String label = line.substring(start, markerIndex);
            if (plainVendorLabel(label)) {
                final VersionNumbers numbers = versionAt(line, markerIndex + marker.length());
                if (numbers != null) {
                    final String vendorLabel = truncate(label.trim());
                    final ToolVendor vendor = "Apple".equals(vendorLabel) ? ToolVendor.APPLE : defaultVendor;
                    return new Match(
                            vendor,
                            vendorLabel,
                            numbers.major(),
                            numbers.minor(),
                            numbers.patch(),
                            line,
                            truncate(line.trim()),
                            identity);
                }
                return null;
            }
            markerIndex = line.indexOf(marker, markerIndex + 1);
        }
        return null;
    }

    /**
     * Reports whether a distributor label is an ordinary banner prefix rather than embedded command text.
     *
     * @param label text before an identifying marker
     * @return {@code true} for letters, digits, spaces and ordinary distributor punctuation
     */
    @Contract(pure = true)
    private static boolean plainVendorLabel(@NotNull final String label) {
        for (int index = 0; index < label.length(); index++) {
            final char character = label.charAt(index);
            if (!(Character.isLetterOrDigit(character)
                    || Character.isWhitespace(character)
                    || character == '.'
                    || character == '_'
                    || character == '+'
                    || character == '-'
                    || character == '('
                    || character == ')'
                    || character == ',')) {
                return false;
            }
        }
        return true;
    }

    /**
     * Finds a version only in the first non-blank custom-tool line.
     *
     * @param lines output lines in order
     * @return the generic match, or {@code null}
     */
    @Nullable
    private static Match firstGeneric(@NotNull final List<String> lines) {
        for (final String line : lines) {
            if (!line.isBlank()) {
                final VersionNumbers numbers = firstVersion(line, 0);
                return numbers == null
                        ? null
                        : new Match(
                                ToolVendor.OTHER,
                                "",
                                numbers.major(),
                                numbers.minor(),
                                numbers.patch(),
                                line,
                                truncate(line.trim()),
                                Identity.OTHER);
            }
        }
        return null;
    }

    /**
     * Finds the first version-like numeric token whose left edge is not part of a tool name.
     *
     * @param line line to scan
     * @param start earliest character to inspect
     * @return parsed numbers, or {@code null} when no admissible first version exists
     */
    @Nullable
    private static VersionNumbers firstVersion(@NotNull final String line, final int start) {
        for (int index = start; index < line.length(); index++) {
            if (isAsciiDigit(line.charAt(index)) && (index == 0 || !isVersionNameCharacter(line.charAt(index - 1)))) {
                return versionAt(line, index);
            }
        }
        return null;
    }

    /**
     * Parses up to three version components at one known numeric-token start.
     *
     * @param line line holding the version
     * @param start first digit of the major component
     * @return parsed components, or {@code null} for an overlong component
     */
    @Nullable
    private static VersionNumbers versionAt(@NotNull final String line, final int start) {
        final NumberPart major = numberPart(line, start);
        if (major == null) {
            return null;
        }
        int minor = 0;
        int patch = 0;
        int end = major.end();
        if (end < line.length() && line.charAt(end) == '.' && end + 1 < line.length()
                && isAsciiDigit(line.charAt(end + 1))) {
            final NumberPart minorPart = numberPart(line, end + 1);
            if (minorPart == null) {
                return null;
            }
            minor = minorPart.value();
            end = minorPart.end();
            if (end < line.length() && line.charAt(end) == '.' && end + 1 < line.length()
                    && isAsciiDigit(line.charAt(end + 1))) {
                final NumberPart patchPart = numberPart(line, end + 1);
                if (patchPart == null) {
                    return null;
                }
                patch = patchPart.value();
                end = patchPart.end();
            }
        }
        return new VersionNumbers(major.value(), minor, patch, end);
    }

    /**
     * Parses one numeric component while rejecting more than nine consecutive digits.
     *
     * @param line line holding the component
     * @param start first digit of the component
     * @return numeric component and exclusive end, or {@code null} when it is overlong
     */
    @Nullable
    private static NumberPart numberPart(@NotNull final String line, final int start) {
        int end = start;
        while (end < line.length() && isAsciiDigit(line.charAt(end))) {
            end++;
        }
        if (end - start > 9) {
            return null;
        }
        return new NumberPart(Integer.parseInt(line.substring(start, end)), end);
    }

    /**
     * Reports whether one character belongs to a tool-name or numeric-token prefix.
     *
     * @param character candidate preceding character
     * @return {@code true} when a following digit is embedded in a name
     */
    @Contract(pure = true)
    private static boolean isVersionNameCharacter(final char character) {
        return Character.isLetterOrDigit(character) || character == '_' || character == '.' || character == '+'
                || character == '-';
    }

    /**
     * Reports whether one character is an ASCII decimal digit.
     *
     * @param character candidate character
     * @return {@code true} for {@code 0} through {@code 9}
     */
    @Contract(pure = true)
    private static boolean isAsciiDigit(final char character) {
        return character >= '0' && character <= '9';
    }

    /**
     * Reports whether one character continues an identifier-like word.
     *
     * @param character candidate character
     * @return {@code true} for a letter, digit or underscore
     */
    @Contract(pure = true)
    private static boolean isWordCharacter(final char character) {
        return Character.isLetterOrDigit(character) || character == '_';
    }

    /**
     * Skips Java whitespace from one offset.
     *
     * @param text text to inspect
     * @param start first candidate offset
     * @return first non-whitespace offset or {@code text.length()}
     */
    private static int skipWhitespace(@NotNull final String text, final int start) {
        int index = start;
        while (index < text.length() && Character.isWhitespace(text.charAt(index))) {
            index++;
        }
        return index;
    }

    /**
     * Extracts the applicable default-target line.
     *
     * @param kind requested tool kind
     * @param line current line
     * @return a bounded target or {@code null}
     */
    @Nullable
    private static String targetFor(@NotNull final ToolKind kind, @NotNull final String line) {
        final Pattern pattern;
        if (kind.family() == ToolKind.Family.C_COMPILER || kind.family() == ToolKind.Family.CLANG_CL) {
            pattern = TARGET;
        } else if (kind == ToolKind.LLC || kind == ToolKind.OPT) {
            pattern = DEFAULT_TARGET;
        } else {
            return null;
        }
        final Matcher matcher = pattern.matcher(line);
        return matcher.find() ? truncate(matcher.group(1)) : null;
    }

    /**
     * Distinguishes a C compiler that positively reported the other family.
     *
     * @param kind requested kind
     * @param sawClang whether any clang identity line appeared
     * @param sawGcc whether any GCC identity line appeared
     * @return mismatch identity or {@link Identity#NONE}
     */
    @NotNull
    private static Identity mismatchIdentity(@NotNull final ToolKind kind,
            final boolean sawClang,
            final boolean sawGcc) {
        if (kind == ToolKind.GCC && sawClang) {
            return Identity.CLANG;
        }
        if ((kind == ToolKind.CLANG || kind == ToolKind.CLANG_CL) && sawGcc) {
            return Identity.GNU;
        }
        return Identity.NONE;
    }

    /**
     * Returns the first present match in explicit parser-priority order.
     *
     * @param matches ordered candidate matches
     * @return first non-null match, or {@code null}
     */
    @Nullable
    private static Match first(@Nullable final Match @NotNull ... matches) {
        for (final Match match : matches) {
            if (match != null) {
                return match;
            }
        }
        return null;
    }

    /**
     * Truncates retained text without leaving a high surrogate at the end.
     *
     * @param text source text
     * @return at most {@link ToolVersion#MAX_LINE} UTF-16 units
     */
    @NotNull
    private static String truncate(@NotNull final String text) {
        if (text.length() <= ToolVersion.MAX_LINE) {
            return text;
        }
        int end = ToolVersion.MAX_LINE;
        if (Character.isHighSurrogate(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(0, end);
    }

    /**
     * Splits only LF, CRLF and CR while retaining no terminator in a line.
     *
     * @param text arbitrary command output
     * @return ordered lines including an empty final line
     */
    @NotNull
    private static List<String> lines(@NotNull final String text) {
        final List<String> result = new ArrayList<>();
        int start = 0;
        for (int index = 0; index < text.length(); index++) {
            final char character = text.charAt(index);
            if (character == '\n' || character == '\r') {
                result.add(text.substring(start, index));
                if (character == '\r' && index + 1 < text.length() && text.charAt(index + 1) == '\n') {
                    index++;
                }
                start = index + 1;
            }
        }
        result.add(text.substring(start));
        return result;
    }

    /**
     * Identifies the grammar relevant to compiler feature probes and mismatch reports.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Identity {

        /**
         * clang or Apple clang output.
         */
        CLANG,

        /**
         * GCC output.
         */
        GNU,

        /**
         * A recognised non-compiler-family output.
         */
        OTHER,

        /**
         * No relevant identifying line.
         */
        NONE
    }

    /**
     * Finds text inside the first complete parenthesis pair at or after an offset.
     *
     * @param line complete line
     * @param start minimum opening-parenthesis offset
     * @return trimmed contents or an empty string
     */
    @NotNull
    private static String parenthesised(@NotNull final String line, final int start) {
        final int open = line.indexOf('(', start);
        final int close = open < 0 ? -1 : line.indexOf(')', open + 1);
        if (close <= open) {
            return "";
        }
        return line.substring(open + 1, close).trim();
    }

    /**
     * Holds parsed numeric version components and the first character after them.
     *
     * @param major major component
     * @param minor minor component
     * @param patch patch component
     * @param end exclusive end of the final component
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record VersionNumbers(int major, int minor, int patch, int end) {
    }

    /**
     * Holds one parsed numeric component and its exclusive end.
     *
     * @param value decimal component value
     * @param end exclusive component end
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record NumberPart(int value, int end) {
    }

    /**
     * Holds an unbounded internal match until it is converted to the public bounded value.
     *
     * @param vendor version authority
     * @param label bounded distributor label
     * @param major major component
     * @param minor minor component
     * @param patch patch component
     * @param rawLine complete identifying line used for Apple build extraction
     * @param line bounded identifying line
     * @param identity feature-probe identity
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Match(@NotNull ToolVendor vendor,
            @NotNull String label,
            int major,
            int minor,
            int patch,
            @NotNull String rawLine,
            @NotNull String line,
            @NotNull Identity identity) {

        /**
         * Converts the neutral match and Apple build marker into a public version.
         *
         * @return immutable public version
         */
        @NotNull
        private ToolVersion toVersion() {
            final OptionalInt llvmMajor;
            if (this.vendor == ToolVendor.UPSTREAM_LLVM) {
                llvmMajor = OptionalInt.of(this.major);
            } else if (this.vendor == ToolVendor.APPLE) {
                final Matcher matcher = APPLE_BUILD.matcher(this.rawLine);
                llvmMajor = matcher.find()
                        ? AppleLlvm.upstreamMajor(Integer.parseInt(matcher.group(1)))
                        : OptionalInt.empty();
            } else {
                llvmMajor = OptionalInt.empty();
            }
            return new ToolVersion(
                    this.vendor, this.label, this.major, this.minor, this.patch, llvmMajor, this.line);
        }
    }
}
