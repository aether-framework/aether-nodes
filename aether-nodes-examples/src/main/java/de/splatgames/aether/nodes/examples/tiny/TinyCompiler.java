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

import de.splatgames.aether.nodes.Language;
import de.splatgames.aether.nodes.analysis.AnalysisCodes;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.code.CodeRegistry;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.driver.CompilerDriver;
import de.splatgames.aether.nodes.driver.CompilerDriverProvider;
import de.splatgames.aether.nodes.driver.CompilerIdentity;
import de.splatgames.aether.nodes.driver.DriverMain;
import de.splatgames.aether.nodes.driver.build.UnitContext;
import de.splatgames.aether.nodes.driver.build.UnitResult;
import de.splatgames.aether.nodes.driver.cache.BuildCacheFactory;
import de.splatgames.aether.nodes.driver.cli.OptionKey;
import de.splatgames.aether.nodes.driver.cli.OptionSet;
import de.splatgames.aether.nodes.driver.cli.StandardOptions;
import de.splatgames.aether.nodes.driver.cli.ValueParser;
import de.splatgames.aether.nodes.driver.input.InputScanner;
import de.splatgames.aether.nodes.driver.output.OutputKind;
import de.splatgames.aether.nodes.driver.output.OutputPath;
import de.splatgames.aether.nodes.driver.output.OutputTarget;
import de.splatgames.aether.nodes.emit.CodeWriter;
import de.splatgames.aether.nodes.emit.sourcemap.SourceMapV3Options;
import de.splatgames.aether.nodes.ir.IrCodes;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.NumberShape;
import de.splatgames.aether.nodes.lex.RuleLexer;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.process.toolchain.ToolResult;
import de.splatgames.aether.nodes.process.toolchain.ToolchainCodes;
import de.splatgames.aether.nodes.process.toolchain.diagnostic.PresumedNames;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.wasm.binary.WasmBinary;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

import static de.splatgames.aether.nodes.examples.tiny.TinyIr.Lowered;
import static de.splatgames.aether.nodes.examples.tiny.TinyKind.COMMENT;
import static de.splatgames.aether.nodes.examples.tiny.TinyKind.IDENT;
import static de.splatgames.aether.nodes.examples.tiny.TinyKind.NUMBER;
import static de.splatgames.aether.nodes.examples.tiny.TinyKind.WHITESPACE;
import static de.splatgames.aether.nodes.examples.tiny.TinySyntax.FunctionDecl;

/**
 * Compiles the tiny function language to WebAssembly, C and native executables.
 *
 * <h2>Language</h2>
 * A function uses {@code fn name(parameters) { let name = expression; return expression; }}. Expressions contain signed
 * 64-bit decimal literals, local names, calls, parentheses, and wrapping {@code +}, {@code -} and {@code *} operations.
 * Functions may call later declarations. The language has no branch syntax; {@link SsaLoop} demonstrates control flow.
 *
 * <h2>Usage</h2>
 * {@link #compile(String, String)} compiles one in-memory unit and returns the WebAssembly and C representations.
 * {@link #driver()} scans {@code .tiny} files and selects WebAssembly, C or a native executable with
 * {@code --target=wasm}, {@code --target=c} or {@code --target=native}. Native builds require a supported C compiler
 * and report its failures as diagnostics.
 *
 * <h2>Thread safety</h2>
 * Static language and option configuration is immutable. Compilation calls and drivers returned by {@link #driver()}
 * are safe for concurrent use; every invocation owns its source map, diagnostics and backend builders.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see WasmFromStructure
 */
public final class TinyCompiler {

    /**
     * User-visible call and grouping nesting limit.
     */
    static final int MAX_GROUP_NESTING = 512;

    // @formatter:off
    // @start region="tinyLanguage"
    /**
     * Reusable immutable lexer and language-facade configuration.
     */
    @NotNull
    static final Language LANGUAGE = Language.builder(
                    "tiny",
                    TinyKind.KINDS,
                    RuleLexer.builder(TinyKind.KINDS)
                            .whitespace(CharClass.PATTERN_WHITE_SPACE, WHITESPACE)
                            .lineComment("//", COMMENT)
                            .identifiers(CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART, IDENT)
                            .number(NumberShape.decimalInteger(), NUMBER)
                            .punctuation()
                            .build())
            .codes(TinyCodes.class)
            .build();
    // @end
    // @formatter:on

    /**
     * Selects the one output representation written by the compiler driver.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Target {

        /**
         * WebAssembly 2 binary module.
         */
        WASM,

        /**
         * Portable C11 source translation unit.
         */
        C,

        /**
         * Native executable compiled from generated C.
         */
        NATIVE
    }

    // @formatter:off
    // @start region="tinyOptions"
    /**
     * Driver output target; changes invalidate cached artifacts.
     */
    @NotNull
    static final OptionKey<Target> TARGET = OptionKey.value("--target", ValueParser.choice(Target.class))
            .defaultValue(Target.WASM)
            .help("wasm, c or native")
            .build();
    // @end
    // @formatter:on

    /**
     * Diagnostic registry used for explanation lookup and cache replay.
     */
    @NotNull
    private static final CodeRegistry CODES = CodeRegistry.builder()
            .addEnum(TinyCodes.class)
            .addEnum(AnalysisCodes.class)
            .addEnum(IrCodes.class)
            .addEnum(ToolchainCodes.class)
            .build();

    /**
     * Prevents construction of the stateless compiler entry point.
     */
    private TinyCompiler() {
    }

    /**
     * Holds one completed in-memory tiny compilation.
     *
     * <p>{@code wasm} and {@code c} are both present exactly when diagnostics contain no errors. The source map owns
     * all diagnostic and backend mapping spans. The value is immutable and thread-safe.
     *
     * @param diagnostics immutable ordered diagnostics
     * @param sources source lineage owning every span
     * @param wasm emitted module, or {@code null} after errors
     * @param c emitted C translation unit, or {@code null} after errors
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Compilation(@NotNull DiagnosticList diagnostics, @NotNull SourceMap sources,
                              @Nullable WasmBinary wasm, @Nullable String c) {

        /**
         * Rejects missing mandatory values or inconsistent backend presence.
         *
         * @throws NullPointerException if {@code diagnostics} or {@code sources} is {@code null}
         * @throws IllegalArgumentException if exactly one backend is present
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Compilation {
            Objects.requireNonNull(diagnostics, "diagnostics");
            Objects.requireNonNull(sources, "sources");
            if ((wasm == null) != (c == null)) {
                throw new IllegalArgumentException("WebAssembly and C outputs must be present together");
            }
        }

        /**
         * Renders all diagnostics through the tiny language's deterministic human renderer.
         *
         * @return empty text for a clean compilation, otherwise LF-terminated diagnostics
         */
        @NotNull
        public String render() {
            return LANGUAGE.render(this.diagnostics, this.sources);
        }
    }

    /**
     * Compiles one in-memory source unit to both backend representations.
     *
     * <p>Malformed source text always returns diagnostics instead of throwing. The unit path is retained for
     * diagnostics and C line directives but need not end in {@code .tiny}; the extension requirement belongs only to
     * driver output naming.
     *
     * @param unitPath source path displayed in diagnostics and generated C
     * @param text complete tiny source text
     * @return finished compilation with both outputs or neither
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code unitPath} contains a lone surrogate that C line directives cannot
     *         encode
     */
    @NotNull
    public static Compilation compile(@NotNull final String unitPath, @NotNull final String text) {
        Objects.requireNonNull(unitPath, "unitPath");
        Objects.requireNonNull(text, "text");
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of(unitPath, text));
        final Diagnostics diagnostics = LANGUAGE.newDiagnostics();
        final Lowered lowered = parseAndLower(unit, diagnostics, Cancellation.NONE);
        if (diagnostics.hasErrors()) {
            return new Compilation(diagnostics.finish(), sources, null, null);
        }
        final WasmBinary wasm = TinyWasm.emit(lowered, null);
        final String c = TinyC.emit(lowered, unit, unitPath).toString();
        return new Compilation(diagnostics.finish(), sources, wasm, c);
    }

    /**
     * Runs the common parser and iterative lowering path.
     *
     * @param unit source unit
     * @param diagnostics open collector
     * @param cancellation cooperative cancellation token
     * @return lowered declarations and CFGs, including placeholders after source errors
     */
    @NotNull
    private static Lowered parseAndLower(@NotNull final SourceUnit unit, @NotNull final Diagnostics diagnostics,
                                         @NotNull final Cancellation cancellation) {
        final ParseResult<List<FunctionDecl>> parsed = LANGUAGE.parseValue(
                unit, diagnostics, cancellation, TinyParser::new, TinyParser::file);
        return TinyIr.lower(Objects.requireNonNullElse(parsed.value(), List.of()), diagnostics, cancellation);
    }

    /**
     * Compiles one driver unit and writes the selected output into its transaction.
     *
     * <p>A path without {@code .tiny}, or whose final path segment is exactly {@code .tiny}, reports {@code TY0002}.
     * Source diagnostics suppress all output. The WebAssembly target writes the module and a source map with embedded
     * source text, so it never publishes an output at the input's extension. The module's source-map URL is a
     * percent-encoded relative URL, including a leading {@code ./} when a colon would otherwise form a scheme.
     *
     * @param context active unit compilation context
     * @return no language-specific interface value
     * @throws UncheckedIOException if native-build temporary files cannot be created, read or removed
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    static UnitResult<Void> compileUnit(@NotNull final UnitContext<Void> context) {
        final String path = context.unitId().path();
        final int stemEnd = path.length() - ".tiny".length();
        final boolean hasTinySuffix = stemEnd >= 0 && path.endsWith(".tiny");
        final int fileStart = hasTinySuffix ? path.lastIndexOf('/', stemEnd - 1) + 1 : 0;
        if (!hasTinySuffix || fileStart == stemEnd) {
            final Span span = Span.empty(context.source().id(), 0);
            final ErrorReported _ = context.diagnostics().build(
                            TinyCodes.SOURCE_EXTENSION,
                            span,
                            TinyCodes.SOURCE_EXTENSION.message(Arg.path("path", path)))
                    .emitError();
            return UnitResult.none();
        }
        final String stem = path.substring(0, path.length() - ".tiny".length());
        final Lowered lowered = parseAndLower(
                context.source(), context.diagnostics(), context.cancellation());
        if (context.diagnostics().hasErrors()) {
            return UnitResult.none();
        }
        switch (context.options().get(TARGET)) {
            case WASM -> {
                final OutputPath output = OutputPath.of(stem + ".wasm");
                final OutputPath sourceMap = OutputPath.of(stem + ".wasm.map");
                final WasmBinary binary = TinyWasm.emit(lowered, encodedRelativeUrl(sourceMap.fileName()));
                context.outputs().write(output, binary.bytes());
                context.outputs().writeString(sourceMap, binary.sourceMapV3(
                        output.fileName(), context.sources(), SourceMapV3Options.defaults().withSourcesContent(true)));
                context.artifact(output, OutputKind.OTHER);
            }
            // @formatter:off
            // @start region="tinyTargetSwitchC"
            case C -> {
                final OutputPath output = OutputPath.of(stem + ".c");
                context.outputs().writeString(
                        output,
                        TinyC.emit(lowered, context.source(), context.unitId().toWire()).toString());
                context.artifact(output, OutputKind.SOURCE);
            }
            // @end
            // @formatter:on
            case NATIVE -> compileNative(context, lowered, stem);
        }
        return UnitResult.none();
    }

    /**
     * Encodes one validated output file name as a URL relative to its containing output directory.
     *
     * <p>A leading {@code ./} keeps a colon in the first path segment from being parsed as a scheme. It is retained
     * only when needed, so ordinary source-map URLs remain concise. {@link URI#toASCIIString()} encodes non-ASCII and
     * reserved characters without treating them as output-path syntax.
     *
     * @param fileName validated output file name without a directory component
     * @return percent-encoded relative URL path, with {@code ./} when needed to keep it relative
     * @throws AssertionError if a validated output file name cannot form a URI path
     */
    @NotNull
    private static String encodedRelativeUrl(@NotNull final String fileName) {
        try {
            final String prefix = "./";
            final String encoded = new URI(null, null, prefix + fileName, null).toASCIIString();
            return fileName.indexOf(':') >= 0 ? encoded : encoded.substring(prefix.length());
        } catch (final URISyntaxException exception) {
            throw new AssertionError("validated output file name cannot form a URI path", exception);
        }
    }

    /**
     * Builds and publishes one native executable through the C toolchain facade.
     *
     * @param context active unit compilation context
     * @param lowered successfully lowered declarations and bodies
     * @param stem injective output stem
     * @throws UncheckedIOException if temporary files cannot be created, read or removed
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    private static void compileNative(@NotNull final UnitContext<Void> context, @NotNull final Lowered lowered,
                                      @NotNull final String stem) {
        if (!TinyC.hasEntryPoint(lowered)) {
            final Span span = missingEntryPointSpan(context.source(), lowered);
            final ErrorReported _ = context.diagnostics().build(
                            TinyCodes.NO_ENTRY_POINT,
                            span,
                            TinyCodes.NO_ENTRY_POINT.message())
                    .emitError();
            return;
        }
        final PresumedNames.Builder names = PresumedNames.builder();
        final String presumedName = names.register(context.source());
        final CodeWriter c = TinyC.emit(lowered, context.source(), presumedName);
        final Path directory;
        try {
            directory = Files.createTempDirectory("tinyc");
        } catch (final IOException exception) {
            throw new UncheckedIOException("could not create the tiny native-build directory", exception);
        }
        final Path executable = directory.resolve(nativeProgramName());
        try {
            // @formatter:off
            // @start region="tinyNativeRun"
            final ToolResult result = CThroughToolchain.executable(
                    c, names.build(), context.sources(), executable, context.cancellation());
            context.diagnostics().emitAll(result.diagnostics());
            if (result instanceof ToolResult.Succeeded) {
                final OutputPath output = OutputPath.of(stem + ".bin");
                context.outputs().write(output, Files.readAllBytes(executable));
                context.artifact(output, OutputKind.EXECUTABLE);
            }
            // @end
            // @formatter:on
        } catch (final IOException exception) {
            throw new UncheckedIOException("could not read the tiny native executable", exception);
        } finally {
            deleteNativeDirectory(directory, executable);
        }
    }

    /**
     * Finds the best source anchor for a missing native entry point.
     *
     * @param source compiled source unit
     * @param lowered declarations inspected for a parameterized {@code main}
     * @return the incompatible {@code main} name span, or the empty source-start span when no {@code main} exists
     */
    @NotNull
    private static Span missingEntryPointSpan(@NotNull final SourceUnit source, @NotNull final Lowered lowered) {
        for (final FunctionDecl function : lowered.functions()) {
            if (function.name().text().equals("main")) {
                return function.nameSpan();
            }
        }
        return Span.empty(source.id(), 0);
    }

    /**
     * Returns the compiler output name expected by the host platform.
     *
     * @return {@code program.exe} on Windows and {@code program} elsewhere
     */
    @NotNull
    private static String nativeProgramName() {
        return System.getProperty("os.name", "").startsWith("Windows") ? "program.exe" : "program";
    }

    /**
     * Removes the exact native output and directory owned by one unit build.
     *
     * @param directory owned temporary directory
     * @param executable owned compiler output
     * @throws UncheckedIOException if either owned path cannot be removed
     */
    static void deleteNativeDirectory(@NotNull final Path directory, @NotNull final Path executable) {
        try {
            Files.deleteIfExists(executable);
        } catch (final IOException outputFailure) {
            try {
                Files.deleteIfExists(directory);
            } catch (final IOException directoryFailure) {
                outputFailure.addSuppressed(directoryFailure);
            }
            throw new UncheckedIOException("could not remove the tiny native-build output", outputFailure);
        }
        try {
            Files.deleteIfExists(directory);
        } catch (final IOException exception) {
            throw new UncheckedIOException("could not remove the tiny native-build directory", exception);
        }
    }

    // @formatter:off
    // @start region="tinyDriver"
    /**
     * Creates a complete reusable compiler driver for {@code .tiny} sources.
     *
     * <p>Native action keys include the selected C compiler's content-derived fingerprint. WebAssembly and C action
     * keys do not probe or depend on a native compiler.
     *
     * @return a new immutable driver using directory output and the standard content-addressed cache
     */
    @NotNull
    public static CompilerDriver driver() {
        return CompilerDriver.builder(CompilerIdentity.of("tiny", "0.1.0", TinyCompiler.class))
                .options(OptionSet.builder()
                        .addAll(OptionSet.standard())
                        .add(TARGET)
                        .build())
                .sources(InputScanner.extensions(".tiny"))
                .<Void>compiler(TinyCompiler::compileUnit, null)
                .output((options, workingDirectory) -> OutputTarget.directory(
                        workingDirectory.resolve(options.get(StandardOptions.OUTPUT))))
                .cache(BuildCacheFactory.standard())
                .keyMaterial((options, key) -> {
                    if (options.get(TARGET) == Target.NATIVE) {
                        key.put("c-compiler", CThroughToolchain.compilerFingerprint());
                    }
                })
                .codes(CODES)
                .build();
    }
    // @end
    // @formatter:on

    /**
     * Runs the tiny compiler and exits with the driver's stable process status.
     *
     * <p>A direct invocation may use {@code tiny --target=wasm -o build/tiny src}.
     *
     * @param args raw command-line arguments
     * @throws NullPointerException if {@code args} or an element is {@code null}
     */
    public static void main(@NotNull final String[] args) {
        DriverMain.exit(driver(), args);
    }

    // @formatter:off
    // @start region="tinyProvider"
    /**
     * Supplies the tiny compiler to build-tool service discovery.
     *
     * <p>The provider is stateless and thread-safe. Each creation call returns a fresh immutable driver.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Provider implements CompilerDriverProvider {

        /**
         * Creates a stateless provider for service loading.
         */
        public Provider() {
        }

        /**
         * Returns the driver-selection language name.
         *
         * @return {@code tiny}
         */
        @NotNull
        @Override
        public String language() {
            return "tiny";
        }

        /**
         * Creates a tiny compiler driver.
         *
         * @return a new configured driver
         */
        @NotNull
        @Override
        public CompilerDriver create() {
            return driver();
        }
    }
    // @end
    // @formatter:on
}
