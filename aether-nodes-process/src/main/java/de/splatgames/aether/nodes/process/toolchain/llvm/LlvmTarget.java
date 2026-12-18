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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.process.exec.Command;
import de.splatgames.aether.nodes.process.exec.Exec;
import de.splatgames.aether.nodes.process.exec.ExecOutcome;
import de.splatgames.aether.nodes.process.exec.ExecResult;
import de.splatgames.aether.nodes.process.exec.ProcessEnvironment;
import de.splatgames.aether.nodes.process.exec.Stdin;
import de.splatgames.aether.nodes.process.toolchain.ToolInstallation;
import de.splatgames.aether.nodes.process.toolchain.ToolKind;
import de.splatgames.aether.nodes.process.toolchain.ToolVendor;
import de.splatgames.aether.nodes.process.toolchain.ToolchainProbe;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Carries the target triple and data layout that a clang installation writes into LLVM IR.
 *
 * <p>The values are read from a real empty module rather than inferred from a requested triple. This matters because a
 * driver can canonicalize the triple and the data layout of the same target can differ between LLVM majors. The
 * resulting {@link #header()} is valid as the first text in a generated module:
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=probeLlvmTarget :
 * final LlvmTarget target = LlvmTarget.probe(clang, null);
 * if (target == null) {
 *     return "";
 * }
 * return target.header() + "define i32 @main() {\n  ret i32 0\n}\n";
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Probing</h2>
 * {@link #probe(ToolInstallation, String, Cancellation)} starts one clang driver process under a minimal environment
 * and a 30-second toolchain-probe limit. It returns {@code null} for a non-clang installation, an unsafe requested
 * triple, a
 * target the driver cannot generate, a launch or timeout failure, or malformed module output. Cancellation and thread
 * interruption throw {@link CancelledException}. The probe is not memoized; callers retain the returned value.
 *
 * <p>On x86-64 Linux the empty-module run was measured at about 25 ms with clang 17 and clang 21. No target value is
 * hard-coded, and no separate effective-triple command is run.
 *
 * <h2>Thread safety</h2>
 * Values are immutable and thread-safe. Concurrent probes own independent process resources.
 *
 * @param triple canonical module target triple printed by clang
 * @param dataLayout module data-layout string, or an empty string when clang omitted it
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LlvmWindow
 */
public record LlvmTarget(@NotNull String triple, @NotNull String dataLayout) {

    /**
     * Maximum requested target length in UTF-16 units.
     */
    private static final int MAX_REQUESTED_TRIPLE = 128;

    /**
     * Maximum module header lines inspected.
     */
    private static final int MAX_HEADER_LINES = 64;

    /**
     * Prefix of a module data-layout declaration.
     */
    @NotNull
    private static final String DATA_LAYOUT_PREFIX = "target datalayout = \"";

    /**
     * Prefix of a module target-triple declaration.
     */
    @NotNull
    private static final String TRIPLE_PREFIX = "target triple = \"";

    /**
     * Rejects values that could escape their quoted LLVM header line.
     *
     * @throws NullPointerException if a component is {@code null}
     * @throws IllegalArgumentException if {@code triple} is empty, or either component contains a quote, backslash,
     *         control character or DEL
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LlvmTarget {
        Objects.requireNonNull(triple, "triple");
        Objects.requireNonNull(dataLayout, "dataLayout");
        if (triple.isEmpty()) {
            throw new IllegalArgumentException("triple must not be empty");
        }
        requireHeaderValue("triple", triple);
        requireHeaderValue("dataLayout", dataLayout);
    }

    /**
     * Probes a clang installation without an external cancellation request.
     *
     * @param clang clang or clang-backed {@link ToolKind#CC} installation
     * @param requestedTriple requested target spelling, or {@code null} for the installation default
     * @return the module target, or {@code null} when it cannot be obtained
     * @throws NullPointerException if {@code clang} is {@code null}
     * @throws CancelledException if the calling thread is interrupted
     */
    @Blocking
    @Nullable
    public static LlvmTarget probe(@NotNull final ToolInstallation clang,
            @Nullable final String requestedTriple) {
        return probe(clang, requestedTriple, Cancellation.NONE);
    }

    /**
     * Probes a clang installation by compiling empty C input to textual LLVM IR.
     *
     * <p>Cancellation is checked before installation and requested-triple validation, so a cancelled call always
     * throws. A requested triple contains one to 128 ASCII letters, digits, dots, underscores, plus signs or hyphens.
     * It does not begin with a hyphen. Invalid values return {@code null} without starting a process. The child
     * receives empty standard input and a minimal environment. Its limits come from
     * {@link ToolchainProbe#defaultLimits()}.
     *
     * @param clang clang or clang-backed {@link ToolKind#CC} installation
     * @param requestedTriple requested target spelling, or {@code null} for the installation default
     * @param cancellation cooperative cancellation token
     * @return the module target, or {@code null} for an unsupported installation, target, run or output
     * @throws NullPointerException if {@code clang} or {@code cancellation} is {@code null}
     * @throws CancelledException if cancellation or thread interruption is observed
     */
    @Blocking
    @Nullable
    public static LlvmTarget probe(@NotNull final ToolInstallation clang,
            @Nullable final String requestedTriple,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(clang, "clang");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();
        if (!isClangDriver(clang) || requestedTriple != null && !isRequestedTriple(requestedTriple)) {
            return null;
        }
        final List<String> arguments = new ArrayList<>(9);
        if (requestedTriple != null) {
            arguments.add("--target=" + requestedTriple);
        }
        arguments.addAll(List.of("-S", "-emit-llvm", "-x", "c", "-", "-o", "-"));
        final Command command = clang.command(arguments)
                .withEnvironment(ProcessEnvironment.minimal())
                .withStdin(Stdin.empty());
        final Cancellation effective = Cancellation.anyOf(
                cancellation, () -> Thread.currentThread().isInterrupted());
        final ExecResult result = Exec.run(command, ToolchainProbe.defaultLimits(), effective);
        if (result.outcome() instanceof ExecOutcome.Cancelled) {
            cancellation.checkCancelled();
            throw CancelledException.shared();
        }
        if (!(result.outcome() instanceof ExecOutcome.Exited exited) || exited.code() != 0) {
            return null;
        }
        return parse(result.stdout().utf8());
    }

    /**
     * Returns the target declarations to place at the start of an LLVM module.
     *
     * <p>The data-layout line is omitted when {@link #dataLayout()} is empty. The triple line is always present. Every
     * emitted line ends with a line feed.
     *
     * @return one or two unescaped LLVM target declarations
     */
    @NotNull
    @Contract(pure = true)
    public String header() {
        final String tripleLine = TRIPLE_PREFIX + this.triple + "\"\n";
        if (this.dataLayout.isEmpty()) {
            return tripleLine;
        }
        return DATA_LAYOUT_PREFIX + this.dataLayout + "\"\n" + tripleLine;
    }

    /**
     * Parses target declarations from the bounded header prefix of textual LLVM IR.
     *
     * <p>The scan accepts line feed, carriage-return line feed and lone carriage-return separators. It stops at the
     * first definition, declaration, global, metadata or local-value line and never examines more than 64 lines. A
     * missing layout produces an empty layout; a missing or unsafe triple produces {@code null}.
     *
     * @param moduleText textual LLVM module output
     * @return the parsed target, or {@code null} when the bounded header is not usable
     * @throws NullPointerException if {@code moduleText} is {@code null}
     */
    @Nullable
    static LlvmTarget parse(@NotNull final String moduleText) {
        Objects.requireNonNull(moduleText, "moduleText");
        String layout = null;
        String triple = null;
        int start = 0;
        int lines = 0;
        while (start <= moduleText.length() && lines < MAX_HEADER_LINES) {
            int end = start;
            while (end < moduleText.length() && moduleText.charAt(end) != '\n' && moduleText.charAt(end) != '\r') {
                end++;
            }
            final String line = moduleText.substring(start, end);
            lines++;
            if (isHeaderEnd(line)) {
                break;
            }
            if (layout == null && line.startsWith(DATA_LAYOUT_PREFIX)) {
                layout = quotedValue(line, DATA_LAYOUT_PREFIX);
                if (layout == null) {
                    return null;
                }
            }
            if (triple == null && line.startsWith(TRIPLE_PREFIX)) {
                triple = quotedValue(line, TRIPLE_PREFIX);
                if (triple == null) {
                    return null;
                }
            }
            if (end == moduleText.length()) {
                break;
            }
            if (moduleText.charAt(end) == '\r' && end + 1 < moduleText.length()
                    && moduleText.charAt(end + 1) == '\n') {
                end++;
            }
            start = end + 1;
        }
        if (triple == null) {
            return null;
        }
        try {
            return new LlvmTarget(triple, layout == null ? "" : layout);
        } catch (final IllegalArgumentException exception) {
            return null;
        }
    }

    /**
     * Reports whether an installation can act as the clang GNU-style C driver.
     *
     * @param tool candidate installation
     * @return {@code true} for upstream or Apple clang under kind {@code CLANG} or {@code CC}
     */
    private static boolean isClangDriver(@NotNull final ToolInstallation tool) {
        final ToolVendor vendor = tool.version().vendor();
        return (vendor == ToolVendor.UPSTREAM_LLVM || vendor == ToolVendor.APPLE)
                && (tool.kind().equals(ToolKind.CLANG) || tool.kind().equals(ToolKind.CC));
    }

    /**
     * Checks the non-shell target grammar accepted by the probe.
     *
     * @param triple requested spelling
     * @return whether the spelling can be appended to one {@code --target=} argument
     */
    private static boolean isRequestedTriple(@NotNull final String triple) {
        if (triple.isEmpty() || triple.length() > MAX_REQUESTED_TRIPLE || triple.charAt(0) == '-') {
            return false;
        }
        for (int index = 0; index < triple.length(); index++) {
            final char character = triple.charAt(index);
            if (!(character >= 'A' && character <= 'Z'
                    || character >= 'a' && character <= 'z'
                    || character >= '0' && character <= '9'
                    || character == '.' || character == '_' || character == '+' || character == '-')) {
                return false;
            }
        }
        return true;
    }

    /**
     * Reports whether a line begins LLVM IR content after the module header.
     *
     * @param line current line without its terminator
     * @return {@code true} when header scanning must stop before the line
     */
    private static boolean isHeaderEnd(@NotNull final String line) {
        return line.startsWith("define ") || line.startsWith("declare ") || line.startsWith("@")
                || line.startsWith("!") || line.startsWith("%");
    }

    /**
     * Extracts a quoted declaration value whose closing quote is followed only by spaces.
     *
     * @param line complete line without its terminator
     * @param prefix declaration through the opening quote
     * @return extracted value, or {@code null} for a malformed declaration
     */
    @Nullable
    private static String quotedValue(@NotNull final String line, @NotNull final String prefix) {
        int end = line.length();
        while (end > prefix.length() && line.charAt(end - 1) == ' ') {
            end--;
        }
        if (end <= prefix.length() || line.charAt(end - 1) != '"') {
            return null;
        }
        return line.substring(prefix.length(), end - 1);
    }

    /**
     * Rejects characters that require LLVM string escaping or can terminate a line.
     *
     * @param name component name used by the exception
     * @param value candidate header value
     * @throws IllegalArgumentException if a forbidden character occurs
     */
    private static void requireHeaderValue(@NotNull final String name, @NotNull final String value) {
        for (int index = 0; index < value.length(); index++) {
            final char character = value.charAt(index);
            if (character == '"' || character == '\\' || character < 0x20 || character == 0x7f) {
                throw new IllegalArgumentException(name + " contains a character that cannot appear in an LLVM header");
            }
        }
    }
}
