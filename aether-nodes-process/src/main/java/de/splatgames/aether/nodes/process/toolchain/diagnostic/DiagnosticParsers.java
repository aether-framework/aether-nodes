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

package de.splatgames.aether.nodes.process.toolchain.diagnostic;

import de.splatgames.aether.nodes.process.toolchain.ToolFeature;
import de.splatgames.aether.nodes.process.toolchain.ToolInstallation;
import de.splatgames.aether.nodes.process.toolchain.ToolKind;
import de.splatgames.aether.nodes.process.toolchain.ToolVendor;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Supplies immutable parsers for GNU text, GCC JSON, and SARIF diagnostic output.
 *
 * <h2>Selection</h2>
 * {@link #bestFor(ToolInstallation)} chooses GCC JSON when the installation proved support, GCC SARIF as the next
 * structured form, byte-column GNU text for clang-like compilers, and ordinary GNU text otherwise. Clang SARIF is not
 * selected because released clang versions can crash when a diagnostic follows a named {@code #line} directive.
 * {@link #diagnosticArguments(ToolInstallation)} returns matching arguments; a selected parser still accepts plain text
 * when those arguments are not passed.
 *
 * <h2>Bounds and thread safety</h2>
 * Parsing is linear in input length. Invocation bounds ordinary input to its capture policy, which retains 1,310,720
 * bytes by default. The utility and all returned shared parsers are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DiagnosticParser
 */
public final class DiagnosticParsers {

    /**
     * Shared text parser for unknown columns.
     */
    @NotNull
    private static final DiagnosticParser GNU_UNKNOWN =
            new GnuTextParser(ToolLocation.ColumnKind.UNKNOWN, GnuTextParser.Embedded.NONE);

    /**
     * Shared text parser for UTF-8 byte columns.
     */
    @NotNull
    private static final DiagnosticParser GNU_BYTE =
            new GnuTextParser(ToolLocation.ColumnKind.BYTE, GnuTextParser.Embedded.NONE);

    /**
     * Shared text parser for terminal display columns.
     */
    @NotNull
    private static final DiagnosticParser GNU_DISPLAY =
            new GnuTextParser(ToolLocation.ColumnKind.DISPLAY, GnuTextParser.Embedded.NONE);

    /**
     * Shared text parser for UTF-16 columns.
     */
    @NotNull
    private static final DiagnosticParser GNU_UTF16 =
            new GnuTextParser(ToolLocation.ColumnKind.UTF16, GnuTextParser.Embedded.NONE);

    /**
     * Shared text parser for code-point columns.
     */
    @NotNull
    private static final DiagnosticParser GNU_CODE_POINT =
            new GnuTextParser(ToolLocation.ColumnKind.CODE_POINT, GnuTextParser.Embedded.NONE);

    /**
     * Shared GCC JSON plus text parser.
     */
    @NotNull
    private static final DiagnosticParser GCC_JSON =
            new GnuTextParser(ToolLocation.ColumnKind.DISPLAY, GnuTextParser.Embedded.GCC_JSON);

    /**
     * Shared SARIF plus text parser.
     */
    @NotNull
    private static final DiagnosticParser SARIF =
            new GnuTextParser(ToolLocation.ColumnKind.UNKNOWN, GnuTextParser.Embedded.SARIF);

    /**
     * Prevents construction of the static utility.
     */
    private DiagnosticParsers() {
    }

    /**
     * Returns a GNU-style text parser with unknown column units.
     *
     * @return the shared parser
     */
    @NotNull
    @Contract(pure = true)
    public static DiagnosticParser gnuText() {
        return GNU_UNKNOWN;
    }

    /**
     * Returns a GNU-style text parser that assigns one explicit unit to every reported column.
     *
     * @param columnKind unit assigned to parsed columns
     * @return an immutable shared parser
     * @throws NullPointerException if {@code columnKind} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static DiagnosticParser gnuText(@NotNull final ToolLocation.ColumnKind columnKind) {
        Objects.requireNonNull(columnKind, "columnKind");
        return switch (columnKind) {
            case BYTE -> GNU_BYTE;
            case DISPLAY -> GNU_DISPLAY;
            case UTF16 -> GNU_UTF16;
            case CODE_POINT -> GNU_CODE_POINT;
            case UNKNOWN -> GNU_UNKNOWN;
            default -> GNU_UNKNOWN;
        };
    }

    /**
     * Returns a parser for GCC JSON arrays embedded among GNU text lines.
     *
     * @return the shared parser
     */
    @NotNull
    @Contract(pure = true)
    public static DiagnosticParser gccJson() {
        return GCC_JSON;
    }

    /**
     * Returns a parser for SARIF logs embedded among GNU text lines.
     *
     * @return the shared parser
     */
    @NotNull
    @Contract(pure = true)
    public static DiagnosticParser sarif() {
        return SARIF;
    }

    /**
     * Chooses the most reliable parser for one probed installation.
     *
     * @param tool immutable installation and its proven features
     * @return a shared parser that also accepts ordinary text
     * @throws NullPointerException if {@code tool} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static DiagnosticParser bestFor(@NotNull final ToolInstallation tool) {
        Objects.requireNonNull(tool, "tool");
        final ToolKind kind = tool.kind();
        final ToolVendor vendor = tool.version().vendor();
        if ((vendor == ToolVendor.UPSTREAM_LLVM || vendor == ToolVendor.APPLE)
                && (kind.equals(ToolKind.CLANG) || kind.equals(ToolKind.CC) || kind.equals(ToolKind.CLANG_CL))) {
            return GNU_BYTE;
        }
        if (vendor == ToolVendor.GNU && (kind.equals(ToolKind.GCC) || kind.equals(ToolKind.CC))) {
            if (tool.has(ToolFeature.GCC_JSON_DIAGNOSTICS)) {
                return GCC_JSON;
            }
            if (tool.has(ToolFeature.SARIF_DIAGNOSTICS)) {
                return SARIF;
            }
            return GNU_DISPLAY;
        }
        return GNU_UNKNOWN;
    }

    /**
     * Returns compiler arguments that request the output shape read by {@link #bestFor(ToolInstallation)}.
     *
     * <p>Clang-cl receives no added argument because it treats unknown options as warnings. Tools outside the supported
     * C compiler cases receive an empty list.
     *
     * @param tool immutable installation and its proven features
     * @return immutable arguments in command order
     * @throws NullPointerException if {@code tool} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static @Unmodifiable List<String> diagnosticArguments(@NotNull final ToolInstallation tool) {
        Objects.requireNonNull(tool, "tool");
        final ToolKind kind = tool.kind();
        final ToolVendor vendor = tool.version().vendor();
        if ((vendor == ToolVendor.UPSTREAM_LLVM || vendor == ToolVendor.APPLE)
                && kind.equals(ToolKind.CLANG_CL)) {
            return List.of();
        }
        if ((vendor == ToolVendor.UPSTREAM_LLVM || vendor == ToolVendor.APPLE)
                && (kind.equals(ToolKind.CLANG) || kind.equals(ToolKind.CC))) {
            return List.of("-fno-color-diagnostics", "-fno-caret-diagnostics");
        }
        if (vendor == ToolVendor.GNU && (kind.equals(ToolKind.GCC) || kind.equals(ToolKind.CC))) {
            if (tool.has(ToolFeature.GCC_JSON_DIAGNOSTICS)) {
                return List.of("-fdiagnostics-format=json");
            }
            if (tool.has(ToolFeature.SARIF_DIAGNOSTICS)) {
                return List.of("-fdiagnostics-format=sarif-stderr");
            }
            return List.of("-fdiagnostics-color=never", "-fno-diagnostics-show-caret");
        }
        return List.of();
    }
}
