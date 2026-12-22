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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.process.exec.ProcessEnvironment;
import de.splatgames.aether.nodes.process.internal.OsFamily;
import de.splatgames.aether.nodes.process.internal.TempDirectories;
import de.splatgames.aether.nodes.process.toolchain.Invocation;
import de.splatgames.aether.nodes.process.toolchain.InvocationRunner;
import de.splatgames.aether.nodes.process.toolchain.ProbeCandidate;
import de.splatgames.aether.nodes.process.toolchain.ToolInstallation;
import de.splatgames.aether.nodes.process.toolchain.ToolKind;
import de.splatgames.aether.nodes.process.toolchain.ToolResult;
import de.splatgames.aether.nodes.process.toolchain.ToolchainProbe;
import de.splatgames.aether.nodes.process.toolchain.diagnostic.DiagnosticParsers;
import de.splatgames.aether.nodes.process.toolchain.diagnostic.LocationMapper;
import de.splatgames.aether.nodes.process.toolchain.llvm.LlvmWindow;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Compiles one C translation unit to an object or executable with safe defaults.
 *
 * <h2>First build</h2>
 * Detection prefers clang, then gcc, then the platform {@code cc}. A missing installation is a {@link
 * ToolResult.Unavailable} carrying {@code AN0785}, not an exception:
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=buildExecutable :
 * final CUnit unit = CUnit.of("hello.c", "#include <stdio.h>\nint main(void) { puts(\"hello\"); return 0; }\n");
 * final ToolResult result = CBuild.detect().executable(unit, output);
 * return switch (result) {
 *     case ToolResult.Succeeded succeeded -> "built " + succeeded.outputs().getFirst().getFileName();
 *     case ToolResult.Failed failed -> "failed with " + failed.diagnostics().size() + " diagnostics";
 *     case ToolResult.Crashed crashed -> "the compiler crashed";
 *     case ToolResult.Unavailable unavailable -> "no usable C compiler";
 * };
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Result contract</h2>
 * A compiler rejection returns {@link ToolResult.Failed} with one {@code AN0787} backend-bug diagnostic per generated
 * error. Generated-code warnings are {@code AN0788}. Undefined linker symbols remain user errors under
 * {@code AN0790}; a missing library remains a codeless error. Compiler crashes are {@code AN0789}. A vanished
 * executable is unavailable under {@code AN0785}. Success declares exactly the requested absolute normalized output.
 *
 * <p>Clang-family compilers are checked against {@link #window()} before any file is written or process is started. The
 * default window admits untested newer LLVM and unmapped Apple clang versions while rejecting LLVM older than 17.
 * {@link #withWindow(LlvmWindow)} can select the strict tested window. Gcc and open custom drivers are not checked as
 * LLVM tools.
 *
 * <h2>Files and reproducibility</h2>
 * Each build owns a fresh directory containing the UTF-8 unit and compiler intermediates. The profile maps created
 * and real directory paths to {@code .}. When a clang path contains {@code =}, it instead fixes the debug compilation
 * directory because clang cannot encode that path in a prefix-map option. Clang debug builds also turn off the record
 * of the command line that some clang packages add to debug information by default. Release and debug outputs therefore
 * do not retain the random directory. The directory is removed before the method returns, including after failure and
 * cancellation. A tool-created private output is discarded with that directory after failure.
 *
 * <p>The compiler runs with {@link ProcessEnvironment#minimal()} and its temporary files in that directory. On Windows
 * it also receives the variables that lead to Visual Studio and the Windows SDK, such as {@code INCLUDE},
 * {@code LIB}, {@code VCToolsInstallDir} and {@code ProgramData}, when the parent process has them. These variables
 * and the headers and libraries they lead to are not part of {@link ToolInstallation#fingerprint()}. A caller that
 * keeps build results adds what can change between its builds to its own key.
 *
 * <p>The output parent is created before compiler launch. The compiler writes a private relative output which is moved
 * to the requested path only after success. Its name lies outside the {@link CUnit} input-name alphabet and preserves
 * a requested output suffix such as {@code .exe}. Failure to create the output parent, private directory or unit file,
 * or to publish the completed output, throws {@link UncheckedIOException}. On Windows callers name executable outputs
 * with the desired {@code .exe} suffix.
 *
 * <h2>Cancellation and thread safety</h2>
 * Cancellation is checked before filesystem work and throughout tool execution. It throws
 * {@link de.splatgames.aether.nodes.control.CancelledException}; interruption has the same effect. Values are immutable
 * and thread-safe, and concurrent builds own independent private directories and processes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CSafetyProfile
 * @see CUnit
 */
public final class CBuild {

    /**
     * Maximum directory entries visited during private-directory cleanup.
     */
    private static final int TEMP_CLEANUP_ENTRIES = 4_096;

    /**
     * Private output basename outside the portable {@link CUnit} file-name alphabet.
     */
    @NotNull
    private static final String PRIVATE_OUTPUT_BASENAME = "aether-nodes private output";

    /**
     * Parent variables passed to a Windows compiler in addition to the minimal environment.
     *
     * <p>A compiler for Windows takes the C headers, the libraries and the linker from Visual Studio and the Windows
     * SDK. It locates them through the variables of a developer prompt or through installation folders.
     */
    private static final @NotNull String @NotNull [] WINDOWS_SDK_NAMES = {
            "INCLUDE", "LIB", "LIBPATH", "ProgramData", "ProgramFiles", "ProgramFiles(x86)", "ProgramW6432",
            "SystemDrive", "UCRTVersion", "UniversalCRTSdkDir", "VCINSTALLDIR", "VCToolsInstallDir", "VCToolsVersion",
            "VSINSTALLDIR", "WindowsSdkDir", "WindowsSDKVersion", "windir"};

    /**
     * Compiler discovery order.
     */
    @NotNull
    private static final @Unmodifiable List<ToolKind> DETECTION_ORDER =
            List.of(ToolKind.CLANG, ToolKind.GCC, ToolKind.CC);

    /**
     * Selected compiler, or {@code null} after unsuccessful detection.
     */
    @Nullable
    private final ToolInstallation compiler;

    /**
     * Ordered discovery report retained only when no compiler exists.
     */
    @NotNull
    private final @Unmodifiable List<ProbeCandidate> candidates;

    /**
     * Selected safety and optimisation profile.
     */
    @NotNull
    private final CSafetyProfile profile;

    /**
     * Selected clang-family LLVM version policy.
     */
    @NotNull
    private final LlvmWindow window;

    /**
     * Creates one immutable facade snapshot.
     *
     * @param compiler selected compiler, or {@code null}
     * @param candidates ordered unavailable candidates
     * @param profile selected C profile
     * @param window selected LLVM policy
     */
    private CBuild(@Nullable final ToolInstallation compiler,
            @NotNull final List<ProbeCandidate> candidates,
            @NotNull final CSafetyProfile profile,
            @NotNull final LlvmWindow window) {
        this.compiler = compiler;
        this.candidates = List.copyOf(candidates);
        this.profile = profile;
        this.window = window;
    }

    /**
     * Detects a C compiler through the shared system probe.
     *
     * @return an immutable facade, including when no compiler is available
     * @throws de.splatgames.aether.nodes.control.CancelledException if the calling thread is interrupted
     */
    @Blocking
    @NotNull
    public static CBuild detect() {
        return detect(ToolchainProbe.system(), Cancellation.NONE);
    }

    /**
     * Detects a C compiler through a caller-supplied probe without external cancellation.
     *
     * @param probe immutable probe configuration
     * @return an immutable facade, including when no compiler is available
     * @throws NullPointerException if {@code probe} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if the calling thread is interrupted
     */
    @Blocking
    @NotNull
    public static CBuild detect(@NotNull final ToolchainProbe probe) {
        return detect(probe, Cancellation.NONE);
    }

    /**
     * Detects the first usable compiler in clang, gcc and cc order.
     *
     * <p>A clang-family installation below the supported LLVM minimum is remembered and skipped while gcc and cc are
     * considered. If nothing else is available, that clang remains selected so each build returns the explanatory
     * {@code AN0786} diagnostic. If no installation is found, reports for all three kinds are retained in discovery
     * order for {@code AN0785}. Detection never returns {@code null}.
     *
     * <p>The supplied probe controls configured paths and the meaning of {@code CC}. To force a compiler, configure its
     * kind on the probe or pass the discovered installation to {@link #of(ToolInstallation)}.
     *
     * @param probe immutable probe configuration
     * @param cancellation cooperative cancellation token
     * @return an immutable facade, including when no compiler is available
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation or interruption is observed
     */
    @Blocking
    @NotNull
    public static CBuild detect(@NotNull final ToolchainProbe probe,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(probe, "probe");
        Objects.requireNonNull(cancellation, "cancellation");
        final LlvmWindow defaultWindow = LlvmWindow.supported().allowUntested();
        ToolInstallation rejectedClang = null;
        for (final ToolKind kind : DETECTION_ORDER) {
            final ToolInstallation tool = probe.find(kind, cancellation);
            if (tool == null) {
                continue;
            }
            if (!CCompilers.isClangFamily(tool) || defaultWindow.check(tool) == null) {
                return new CBuild(tool, List.of(), CSafetyProfile.release(), defaultWindow);
            }
            if (rejectedClang == null) {
                rejectedClang = tool;
            }
        }
        if (rejectedClang != null) {
            return new CBuild(rejectedClang, List.of(), CSafetyProfile.release(), defaultWindow);
        }
        final List<ProbeCandidate> candidates = new ArrayList<>();
        for (final ToolKind kind : DETECTION_ORDER) {
            candidates.addAll(probe.report(kind, cancellation));
        }
        return new CBuild(null, candidates, CSafetyProfile.release(), defaultWindow);
    }

    /**
     * Creates a facade around an explicitly selected C compiler installation.
     *
     * <p>The LLVM window is checked when a build starts rather than by this factory.
     *
     * @param compiler gcc-compatible or clang-compatible installation
     * @return a new facade with the release profile and untested-allowing supported LLVM window
     * @throws NullPointerException if {@code compiler} is {@code null}
     * @throws IllegalArgumentException if the installation is a known non-C driver or clang-cl
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static CBuild of(@NotNull final ToolInstallation compiler) {
        Objects.requireNonNull(compiler, "compiler");
        if (!CCompilers.isCCompiler(compiler)) {
            throw new IllegalArgumentException(compiler.kind().programName() + " is not a C compiler driver");
        }
        return new CBuild(
                compiler, List.of(), CSafetyProfile.release(), LlvmWindow.supported().allowUntested());
    }

    /**
     * Returns the selected installation.
     *
     * @return immutable compiler, or {@code null} when detection found none
     */
    @Nullable
    @Contract(pure = true)
    public ToolInstallation compiler() {
        return this.compiler;
    }

    /**
     * Returns the safety, optimisation and diagnostic flag profile.
     *
     * @return immutable selected profile
     */
    @NotNull
    @Contract(pure = true)
    public CSafetyProfile profile() {
        return this.profile;
    }

    /**
     * Returns the LLVM version policy applied to clang-family builds.
     *
     * @return immutable selected window
     */
    @NotNull
    @Contract(pure = true)
    public LlvmWindow window() {
        return this.window;
    }

    /**
     * Returns a copy using another compiler flag profile.
     *
     * @param profile selected profile
     * @return a new facade retaining compiler, discovery report and LLVM window
     * @throws NullPointerException if {@code profile} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public CBuild withProfile(@NotNull final CSafetyProfile profile) {
        return new CBuild(
                this.compiler,
                this.candidates,
                Objects.requireNonNull(profile, "profile"),
                this.window);
    }

    /**
     * Returns a copy using another clang-family LLVM version policy.
     *
     * <p>The copy does not repeat detection. A clang skipped in favour of gcc can be selected explicitly with
     * {@link #of(ToolInstallation)} before applying the desired window.
     *
     * @param window selected LLVM window
     * @return a new facade retaining compiler, discovery report and profile
     * @throws NullPointerException if {@code window} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public CBuild withWindow(@NotNull final LlvmWindow window) {
        return new CBuild(
                this.compiler,
                this.candidates,
                this.profile,
                Objects.requireNonNull(window, "window"));
    }

    /**
     * Compiles and links one C unit without an external cancellation request.
     *
     * @param unit translation unit and source attribution
     * @param output requested executable path; name it with {@code .exe} on Windows when required
     * @return settled immutable tool result
     * @throws NullPointerException if an argument is {@code null}
     * @throws UncheckedIOException if output or private build preparation or output publication fails
     * @throws de.splatgames.aether.nodes.control.CancelledException if the calling thread is interrupted
     */
    @Blocking
    @NotNull
    public ToolResult executable(@NotNull final CUnit unit, @NotNull final Path output) {
        return this.executable(unit, output, Cancellation.NONE);
    }

    /**
     * Compiles and links one C unit with cooperative cancellation.
     *
     * <p>The compiler driver performs compilation and linking in one invocation. Generated-code classification
     * preserves {@code AN0790} for undefined symbols and codeless errors for missing libraries while suppressing the
     * driver summary that immediately follows either detail.
     *
     * @param unit translation unit and source attribution
     * @param output requested executable path; name it with {@code .exe} on Windows when required
     * @param cancellation cooperative cancellation token
     * @return settled immutable tool result
     * @throws NullPointerException if an argument is {@code null}
     * @throws UncheckedIOException if output or private build preparation or output publication fails
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation or interruption is observed
     */
    @Blocking
    @NotNull
    public ToolResult executable(@NotNull final CUnit unit,
            @NotNull final Path output,
            @NotNull final Cancellation cancellation) {
        return this.build(unit, output, cancellation, false);
    }

    /**
     * Compiles one C unit to an object without an external cancellation request.
     *
     * @param unit translation unit and source attribution
     * @param output requested object path
     * @return settled immutable tool result
     * @throws NullPointerException if an argument is {@code null}
     * @throws UncheckedIOException if output or private build preparation or output publication fails
     * @throws de.splatgames.aether.nodes.control.CancelledException if the calling thread is interrupted
     */
    @Blocking
    @NotNull
    public ToolResult object(@NotNull final CUnit unit, @NotNull final Path output) {
        return this.object(unit, output, Cancellation.NONE);
    }

    /**
     * Compiles one C unit to an object with cooperative cancellation.
     *
     * @param unit translation unit and source attribution
     * @param output requested object path
     * @param cancellation cooperative cancellation token
     * @return settled immutable tool result
     * @throws NullPointerException if an argument is {@code null}
     * @throws UncheckedIOException if output or private build preparation or output publication fails
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation or interruption is observed
     */
    @Blocking
    @NotNull
    public ToolResult object(@NotNull final CUnit unit,
            @NotNull final Path output,
            @NotNull final Cancellation cancellation) {
        return this.build(unit, output, cancellation, true);
    }

    /**
     * Returns the compiler file name and selected profile without exposing discovery reports.
     *
     * @return bounded facade summary
     */
    @NotNull
    @Override
    public String toString() {
        if (this.compiler == null) {
            return "CBuild[no compiler, " + this.profile + ']';
        }
        final Path fileName = this.compiler.executable().getFileName();
        final String executable = fileName == null ? this.compiler.executable().toString() : fileName.toString();
        return "CBuild[" + executable + ", " + this.profile + ']';
    }

    /**
     * Prepares an isolated build and runs one compiler-driver invocation.
     *
     * @param unit translation unit and source attribution
     * @param output requested output path
     * @param cancellation cooperative cancellation token
     * @param objectOnly whether {@code -c} is passed
     * @return settled immutable tool result
     * @throws NullPointerException if an argument is {@code null}
     * @throws UncheckedIOException if preparation or completed-output publication fails
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation or interruption is observed
     */
    @NotNull
    private ToolResult build(@NotNull final CUnit unit,
            @NotNull final Path output,
            @NotNull final Cancellation cancellation,
            final boolean objectOnly) {
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(output, "output");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();
        if (this.compiler == null) {
            return ToolResult.unavailable(ToolKind.CC, this.candidates);
        }
        if (CCompilers.isClangFamily(this.compiler)) {
            final Diagnostic problem = this.window.check(this.compiler);
            if (problem != null) {
                return new ToolResult.Unavailable(List.of(problem), this.compiler.kind());
            }
        }
        final Path target = output.toAbsolutePath().normalize();
        final Path parent = target.getParent();
        try {
            if (parent != null) {
                Files.createDirectories(parent);
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException("could not create C build output directory", exception);
        }
        final Path directory;
        try {
            directory = TempDirectories.create("aether-nodes-cbuild");
        } catch (final IOException exception) {
            throw new UncheckedIOException("could not create private C build directory", exception);
        }
        try {
            final Path source = directory.resolve(unit.fileName());
            Files.write(source, unit.text().getBytes(StandardCharsets.UTF_8));
            Path realDirectory = null;
            try {
                final Path resolvedDirectory = directory.toRealPath();
                if (!resolvedDirectory.equals(directory)) {
                    realDirectory = resolvedDirectory;
                }
            } catch (final IOException | SecurityException ignored) {
                // The created spelling remains available when a real path cannot be obtained.
            }
            final Path privateOutput = directory.resolve(privateOutputName(target));
            final List<String> arguments = new ArrayList<>(
                    privateDirectoryArguments(this.profile, this.compiler, directory, realDirectory));
            if (objectOnly) {
                arguments.add("-c");
            }
            arguments.addAll(List.of("-x", "c", unit.fileName(), "-o", privateOutput.getFileName().toString()));
            final Invocation invocation = Invocation.builder(this.compiler)
                    .arguments(arguments)
                    .input(source)
                    .output(privateOutput)
                    .mapper(LocationMapper.of(
                            unit.names(), unit.sources(), unit.fileName(), unit.text(), unit.sourceMap()))
                    .generatedCode(true)
                    .environment(environment(directory, OsFamily.current()))
                    .workingDirectory(directory)
                    .build();
            final ToolResult result = InvocationRunner.builder().build().run(invocation, cancellation);
            if (result instanceof ToolResult.Succeeded succeeded) {
                return publishOutput(privateOutput, target, succeeded);
            }
            return result;
        } catch (final IOException exception) {
            throw new UncheckedIOException("could not write private C build input", exception);
        } finally {
            TempDirectories.deleteRecursively(directory, TEMP_CLEANUP_ENTRIES);
        }
    }

    /**
     * Builds profile arguments for one private directory without exposing an unencodable clang path.
     *
     * <p>Gcc accepts a prefix-map source containing {@code =}. Clang parses that delimiter from the left, so an
     * affected debug build uses a fixed compilation directory while compiling the relative unit name. Diagnostic parser
     * arguments retain their profile order in both forms.
     *
     * <p>Some clang packages record the command line in debug information by default, and the prefix-map option names
     * the private directory there. Clang debug builds therefore switch that recording off.
     *
     * @param profile selected safety profile
     * @param compiler selected C compiler
     * @param directory created private directory spelling
     * @param realDirectory resolved private directory spelling, or {@code null} when it matches or cannot be resolved
     * @return immutable compiler arguments for the private directory
     * @throws NullPointerException if {@code profile}, {@code compiler}, or {@code directory} is {@code null}
     */
    @NotNull
    static @Unmodifiable List<String> privateDirectoryArguments(@NotNull final CSafetyProfile profile,
            @NotNull final ToolInstallation compiler,
            @NotNull final Path directory,
            @Nullable final Path realDirectory) {
        Objects.requireNonNull(profile, "profile");
        Objects.requireNonNull(compiler, "compiler");
        Objects.requireNonNull(directory, "directory");
        final boolean clang = CCompilers.isClangFamily(compiler);
        final boolean createdPathNeedsFixedDirectory = clang && containsMapDelimiter(directory);
        CSafetyProfile effectiveProfile = createdPathNeedsFixedDirectory
                ? profile
                : profile.withPrivateFilePrefixMap(directory, ".");
        boolean needsFixedDirectory = createdPathNeedsFixedDirectory;
        if (realDirectory != null) {
            final boolean realPathNeedsFixedDirectory = clang && containsMapDelimiter(realDirectory);
            if (realPathNeedsFixedDirectory) {
                needsFixedDirectory = true;
            } else {
                effectiveProfile = effectiveProfile.withPrivateFilePrefixMap(realDirectory, ".");
            }
        }
        final List<String> arguments = new ArrayList<>(effectiveProfile.arguments(compiler));
        if (clang && !profile.optimized()) {
            final List<String> diagnosticArguments = DiagnosticParsers.diagnosticArguments(compiler);
            final int diagnosticStart = arguments.size() - diagnosticArguments.size();
            arguments.addAll(diagnosticStart, needsFixedDirectory
                    ? List.of("-gno-record-command-line", "-fdebug-compilation-dir=.")
                    : List.of("-gno-record-command-line"));
        }
        return List.copyOf(arguments);
    }

    /**
     * Reports whether a private path cannot be written as a clang prefix-map source.
     *
     * @param path private path spelling
     * @return whether the spelling contains the prefix-map delimiter
     */
    private static boolean containsMapDelimiter(@NotNull final Path path) {
        return path.toString().indexOf('=') >= 0;
    }

    /**
     * Derives a private output name that cannot collide with a valid {@link CUnit} file name.
     *
     * <p>The requested suffix remains present so drivers that infer executable suffixes from an extension receive it.
     *
     * @param target normalized caller-selected output path
     * @return private single-segment compiler output name
     */
    @NotNull
    private static String privateOutputName(@NotNull final Path target) {
        final Path fileName = target.getFileName();
        if (fileName == null) {
            return PRIVATE_OUTPUT_BASENAME;
        }
        final String name = fileName.toString();
        final int suffixStart = name.lastIndexOf('.');
        return suffixStart < 0 ? PRIVATE_OUTPUT_BASENAME : PRIVATE_OUTPUT_BASENAME + name.substring(suffixStart);
    }

    /**
     * Moves a completed private output to the caller-selected target and rewrites the declared result path.
     *
     * <p>A directory is never replaced. A failed publication is an environmental I/O failure rather than a compiler
     * diagnostic because the compiler has already completed successfully.
     *
     * @param privateOutput completed compiler output inside the private directory
     * @param target normalized caller-selected output path
     * @param succeeded successful compiler result whose diagnostics and execution record are retained
     * @return successful result declaring only the caller-selected target
     * @throws UncheckedIOException if the target cannot be replaced
     */
    @NotNull
    private static ToolResult.Succeeded publishOutput(@NotNull final Path privateOutput,
            @NotNull final Path target,
            @NotNull final ToolResult.Succeeded succeeded) {
        try {
            if (Files.isDirectory(target)) {
                Files.move(privateOutput, target);
            }
            Files.move(privateOutput, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (final IOException exception) {
            throw new UncheckedIOException("could not publish C build output", exception);
        }
        return new ToolResult.Succeeded(List.of(target), succeeded.diagnostics(), succeeded.exec());
    }

    /**
     * Builds the minimal compiler environment with intermediates redirected into the private directory.
     *
     * <p>On Windows it also passes the variables that lead to Visual Studio and the Windows SDK.
     *
     * @param directory private build directory
     * @param os host process family
     * @return immutable environment policy
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static ProcessEnvironment environment(@NotNull final Path directory, @NotNull final OsFamily os) {
        Objects.requireNonNull(directory, "directory");
        Objects.requireNonNull(os, "os");
        ProcessEnvironment environment = ProcessEnvironment.minimal();
        if (os.isWindows()) {
            environment = environment.passThrough(WINDOWS_SDK_NAMES)
                    .with("TEMP", directory.toString())
                    .with("TMP", directory.toString());
        } else {
            environment = environment.with("TMPDIR", directory.toString());
        }
        return environment;
    }
}
