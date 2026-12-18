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
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Identifies an external-tool family independently of a concrete installation.
 *
 * <p>The predefined values describe tools for which discovery understands names, output and feature probes. The set is
 * open: {@link #custom(String)} creates identity values for other command-line tools. Values are immutable and
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ToolchainProbe
 */
public final class ToolKind {

    /**
     * The clang C compiler driver.
     */
    @NotNull
    public static final ToolKind CLANG = new ToolKind("clang", "clang", Family.C_COMPILER, true, true);

    /**
     * The clang driver using Microsoft-compatible command-line syntax.
     */
    @NotNull
    public static final ToolKind CLANG_CL = new ToolKind("clang-cl", "clang-cl", Family.CLANG_CL, true, true);

    /**
     * The GNU C compiler driver.
     */
    @NotNull
    public static final ToolKind GCC = new ToolKind("gcc", "gcc", Family.C_COMPILER, true, false);

    /**
     * The platform's conventional C compiler driver.
     */
    @NotNull
    public static final ToolKind CC = new ToolKind("cc", "cc", Family.C_COMPILER, false, false);

    /**
     * The LLVM static compiler.
     */
    @NotNull
    public static final ToolKind LLC = new ToolKind("llc", "llc", Family.LLVM_TOOL, true, true);

    /**
     * The LLVM optimiser.
     */
    @NotNull
    public static final ToolKind OPT = new ToolKind("opt", "opt", Family.LLVM_TOOL, true, true);

    /**
     * The LLVM IR assembler.
     */
    @NotNull
    public static final ToolKind LLVM_AS = new ToolKind("llvm-as", "llvm-as", Family.LLVM_TOOL, true, true);

    /**
     * The LLVM archive tool.
     */
    @NotNull
    public static final ToolKind LLVM_AR = new ToolKind("llvm-ar", "llvm-ar", Family.LLVM_TOOL, true, true);

    /**
     * The LLVM ELF linker driver, discovered by its {@code ld.lld} program name.
     */
    @NotNull
    public static final ToolKind LLD = new ToolKind("lld", "ld.lld", Family.LLD, true, true);

    /**
     * The LLVM WebAssembly linker driver.
     */
    @NotNull
    public static final ToolKind WASM_LD = new ToolKind("wasm-ld", "wasm-ld", Family.LLD, true, true);

    /**
     * The Binaryen WebAssembly optimiser.
     */
    @NotNull
    public static final ToolKind WASM_OPT = new ToolKind("wasm-opt", "wasm-opt", Family.BINARYEN, false, false);

    /**
     * The GNU archive tool.
     */
    @NotNull
    public static final ToolKind AR = new ToolKind("ar", "ar", Family.GNU_AR, false, false);

    /**
     * The Bytecode Alliance WebAssembly command-line toolkit.
     */
    @NotNull
    public static final ToolKind WASM_TOOLS =
            new ToolKind("wasm-tools", "wasm-tools", Family.WASM_TOOLS, false, false);

    /**
     * Predefined kinds in stable declaration order.
     */
    @NotNull
    private static final @Unmodifiable List<ToolKind> BUILT_IN = List.of(
            CLANG, CLANG_CL, GCC, CC, LLC, OPT, LLVM_AS, LLVM_AR, LLD, WASM_LD, WASM_OPT, AR, WASM_TOOLS);

    /**
     * Predefined kinds indexed by stable name.
     */
    @NotNull
    private static final Map<String, ToolKind> BY_NAME = BUILT_IN.stream()
            .collect(Collectors.toUnmodifiableMap(ToolKind::name, Function.identity()));

    /**
     * Grammar accepted for open tool names.
     */
    @NotNull
    private static final Pattern NAME_PATTERN = Pattern.compile("[a-z0-9][a-z0-9._+\\-]{0,63}");

    /**
     * Stable identity name.
     */
    @NotNull
    private final String name;

    /**
     * Executable base name searched by discovery.
     */
    @NotNull
    private final String programName;

    /**
     * Version-output family and feature-probe identity.
     */
    @NotNull
    private final Family family;

    /**
     * Whether directory discovery scans suffixed program names.
     */
    private final boolean versionedNames;

    /**
     * Whether LLVM installation directories apply.
     */
    private final boolean llvmDirectories;

    /**
     * Creates one validated built-in or custom identity.
     *
     * @param name stable identity name
     * @param programName executable base name
     * @param family parser and feature family
     * @param versionedNames whether suffixed names are scanned
     * @param llvmDirectories whether LLVM directories apply
     */
    private ToolKind(@NotNull final String name,
            @NotNull final String programName,
            @NotNull final Family family,
            final boolean versionedNames,
            final boolean llvmDirectories) {
        this.name = name;
        this.programName = programName;
        this.family = family;
        this.versionedNames = versionedNames;
        this.llvmDirectories = llvmDirectories;
    }

    /**
     * Returns a predefined kind or creates an identity for an arbitrary external tool.
     *
     * <p>Names contain one to 64 ASCII lower-case letters, digits, dots, underscores, plus signs or hyphens, and begin
     * with a letter or digit. A predefined name returns its canonical constant. Other names use the same program name,
     * {@code --version}, generic version parsing, and no feature probes or suffixed-name scan.
     *
     * @param name stable tool name
     * @return the matching predefined constant or a new custom value
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} does not match the documented grammar
     */
    @NotNull
    @Contract(pure = true)
    public static ToolKind custom(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        if (!NAME_PATTERN.matcher(name).matches()) {
            throw new IllegalArgumentException("invalid tool name: " + name);
        }
        final ToolKind builtIn = BY_NAME.get(name);
        if (builtIn != null) {
            return builtIn;
        }
        return new ToolKind(name, name, Family.CUSTOM, false, false);
    }

    /**
     * Returns the stable lower-case identity used in fingerprints and text forms.
     *
     * @return the stable name
     */
    @NotNull
    @Contract(pure = true)
    public String name() {
        return this.name;
    }

    /**
     * Returns the executable base name searched in candidate directories.
     *
     * <p>The value differs from {@link #name()} for {@link #LLD}, which searches {@code ld.lld} rather than the generic
     * {@code lld} multi-call driver.
     *
     * @return the executable base name without a version suffix
     */
    @NotNull
    @Contract(pure = true)
    public String programName() {
        return this.programName;
    }

    /**
     * Returns the arguments used to request identifying version output.
     *
     * @return {@code [-v]} for {@link #GCC} and {@link #CC}, otherwise {@code [--version]}
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<String> versionArguments() {
        if (this == GCC || this == CC) {
            return List.of("-v");
        }
        return List.of("--version");
    }

    /**
     * Returns all predefined kinds in stable declaration order.
     *
     * @return an immutable list of the 13 predefined constants
     */
    @NotNull
    @Contract(pure = true)
    public static @Unmodifiable List<ToolKind> builtIn() {
        return BUILT_IN;
    }

    /**
     * Returns the internal parser and feature family.
     *
     * @return the family associated with this identity
     */
    @NotNull
    @Contract(pure = true)
    Family family() {
        return this.family;
    }

    /**
     * Reports whether discovery scans names with numeric major suffixes.
     *
     * @return {@code true} for the LLVM-oriented and GCC predefined kinds that conventionally carry suffixes
     */
    @Contract(pure = true)
    boolean versionedNames() {
        return this.versionedNames;
    }

    /**
     * Reports whether LLVM installation-root and {@code llvm-config} directories apply.
     *
     * @return {@code true} when LLVM directories may contain this tool
     */
    @Contract(pure = true)
    boolean llvmDirectories() {
        return this.llvmDirectories;
    }

    /**
     * Compares stable identity names.
     *
     * @param other candidate value
     * @return {@code true} when both values have the same name
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof ToolKind kind && this.name.equals(kind.name);
    }

    /**
     * Returns the stable-name hash.
     *
     * @return the hash of {@link #name()}
     */
    @Override
    public int hashCode() {
        return this.name.hashCode();
    }

    /**
     * Returns the stable identity name.
     *
     * @return {@link #name()}
     */
    @NotNull
    @Override
    public String toString() {
        return this.name;
    }

    /**
     * Groups built-in tools by their output grammar and applicable probes.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Family {

        /**
         * C compiler accepting GNU-style command lines.
         */
        C_COMPILER,

        /**
         * clang's Microsoft-compatible driver.
         */
        CLANG_CL,

        /**
         * LLVM command-line tool with shared version output.
         */
        LLVM_TOOL,

        /**
         * LLVM linker driver.
         */
        LLD,

        /**
         * GNU archive utility.
         */
        GNU_AR,

        /**
         * Binaryen utility.
         */
        BINARYEN,

        /**
         * Bytecode Alliance WebAssembly utility.
         */
        WASM_TOOLS,

        /**
         * Arbitrary caller-named utility.
         */
        CUSTOM
    }
}
