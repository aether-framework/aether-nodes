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

package de.splatgames.aether.nodes.examples.packets;

import de.splatgames.aether.nodes.Language;
import de.splatgames.aether.nodes.analysis.AnalysisCodes;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.code.CodeRegistry;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.driver.CompilerDriver;
import de.splatgames.aether.nodes.driver.CompilerDriverProvider;
import de.splatgames.aether.nodes.driver.CompilerIdentity;
import de.splatgames.aether.nodes.driver.DriverMain;
import de.splatgames.aether.nodes.driver.build.UnitContext;
import de.splatgames.aether.nodes.driver.build.UnitResult;
import de.splatgames.aether.nodes.driver.cache.BuildCacheFactory;
import de.splatgames.aether.nodes.driver.cli.OptionKey;
import de.splatgames.aether.nodes.driver.cli.OptionSet;
import de.splatgames.aether.nodes.driver.cli.ParsedValue;
import de.splatgames.aether.nodes.driver.cli.StandardOptions;
import de.splatgames.aether.nodes.driver.input.InputScanner;
import de.splatgames.aether.nodes.driver.output.OutputKind;
import de.splatgames.aether.nodes.driver.output.OutputPath;
import de.splatgames.aether.nodes.driver.output.OutputTarget;
import de.splatgames.aether.nodes.emit.CodeWriter;
import de.splatgames.aether.nodes.emit.EmitCodes;
import de.splatgames.aether.nodes.emit.literal.JavaNames;
import de.splatgames.aether.nodes.emit.sourcemap.SmapOptions;
import de.splatgames.aether.nodes.emit.sourcemap.SmapWriter;
import de.splatgames.aether.nodes.jvm.EmittedClass;
import de.splatgames.aether.nodes.jvm.JvmCodes;
import de.splatgames.aether.nodes.jvm.JvmEmitResult;
import de.splatgames.aether.nodes.jvm.JvmEmitter;
import de.splatgames.aether.nodes.jvm.line.LineMapper;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.NumberShape;
import de.splatgames.aether.nodes.lex.RuleLexer;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.pipeline.PipelineResult;
import de.splatgames.aether.nodes.pipeline.PipelineStatus;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.util.List;
import java.util.Objects;

import static de.splatgames.aether.nodes.examples.packets.PacketAnalysis.Resolved;
import static de.splatgames.aether.nodes.examples.packets.PacketKind.COMMENT;
import static de.splatgames.aether.nodes.examples.packets.PacketKind.IDENT;
import static de.splatgames.aether.nodes.examples.packets.PacketKind.NUMBER;
import static de.splatgames.aether.nodes.examples.packets.PacketKind.WHITESPACE;
import static de.splatgames.aether.nodes.examples.packets.PacketSyntax.Layout;

/**
 * Compiles a compact packet-layout language to mapped Java source and optional fixed-size class files.
 *
 * <h2>Language</h2>
 * A structure declares reusable fields with {@code struct Name { type field; }}. A packet declares a top-level message
 * and non-negative id with {@code packet Name = 0x01 { type field; }}. Builtin types are {@code u8}, {@code u16},
 * {@code i32} and {@code i64}; fields may also use structures declared in the same unit.
 *
 * <h2>Usage</h2>
 * {@link #compile(String, String, String)} provides an in-memory entry point. {@link #driver()} scans {@code .packets}
 * files, preserves unit directories below the configured output package, and writes Java, SMAP and optional class
 * files.
 *
 * <h2>Thread safety</h2>
 * Static configuration is immutable. Compilation calls and drivers returned by {@link #driver()} are safe for
 * concurrent use; each call owns its source map and diagnostic collector.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PacketCodecs
 */
public final class PacketCompiler {

    // @formatter:off
    // @start region="packetLanguage"
    /**
     * Reusable immutable lexer and language-facade configuration.
     */
    @NotNull
    static final Language LANGUAGE = Language.builder(
                    "packets",
                    PacketKind.KINDS,
                    RuleLexer.builder(PacketKind.KINDS)
                            .whitespace(CharClass.PATTERN_WHITE_SPACE, WHITESPACE)
                            .lineComment("//", COMMENT)
                            .identifiers(CharClass.ASCII_IDENT_START, CharClass.ASCII_IDENT_PART, IDENT)
                            .number(NumberShape.decimalInteger().withRadixPrefixes(), NUMBER)
                            .punctuation()
                            .build())
            .codes(PacketCodes.class)
            .build();
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="packetOptions"
    /**
     * Base package used for generated Java and class files.
     */
    @NotNull
    static final OptionKey<String> PACKAGE = OptionKey.value("--package", PacketCompiler::parsePackage)
            .defaultValue("generated.packets")
            .metavar("name")
            .help("package of the generated codecs")
            .build();

    /**
     * Whether the driver also writes one fixed-size class file per unit.
     */
    @NotNull
    static final OptionKey<Boolean> SIZES_CLASS = OptionKey.flag("--sizes-class")
            .help("also emit a class file with the fixed sizes")
            .build();
    // @end
    // @formatter:on

    /**
     * Diagnostic registry used for explanation lookup and cache replay.
     */
    @NotNull
    private static final CodeRegistry CODES = CodeRegistry.builder()
            .addEnum(PacketCodes.class)
            .addEnum(AnalysisCodes.class)
            .addEnum(JvmCodes.class)
            .addEnum(EmitCodes.class)
            .build();

    /**
     * Prevents construction of the stateless compiler entry point.
     */
    private PacketCompiler() {
    }

    /**
     * Holds one completed in-memory packet compilation.
     *
     * <p>The Java path, Java source and SMAP are all {@code null} exactly when diagnostics contain errors. The retained
     * source map owns every diagnostic and mapping span.
     *
     * @param diagnostics immutable ordered diagnostics
     * @param sources source lineage owning all spans
     * @param javaPath root-relative generated Java path, or {@code null} after errors
     * @param java generated Java source, or {@code null} after errors
     * @param smap generated SMAP text, or {@code null} after errors
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Compilation(@NotNull DiagnosticList diagnostics, @NotNull SourceMap sources,
                              @Nullable String javaPath, @Nullable String java, @Nullable String smap) {

        /**
         * Renders all diagnostics through the packet language's deterministic human renderer.
         *
         * @return empty text for a clean compilation, otherwise LF-terminated diagnostics
         */
        @NotNull
        public String render() {
            return LANGUAGE.render(this.diagnostics, this.sources);
        }
    }

    /**
     * Carries a successful middle-end result and generated source between compiler entry points.
     *
     * @param packageName generated Java package
     * @param holder generated holder simple name
     * @param resolved resolved layouts and fixed sizes
     * @param java generated Java writer and mappings
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Translation(@NotNull String packageName, @NotNull String holder, @NotNull Resolved resolved,
                       @NotNull CodeWriter java) {

        /**
         * Returns the root-relative Java output path.
         *
         * @return package path followed by the holder's source file
         */
        @NotNull
        String javaPath() {
            return this.packageName.replace('.', '/') + "/" + this.holder + ".java";
        }
    }

    /**
     * Compiles one in-memory unit through parsing, analysis and mapped Java emission.
     *
     * <p>{@code unitPath} is a root-relative slash-separated path. It controls the holder name and generated
     * subpackage. Malformed source always returns diagnostics instead of throwing. An invalid base package is API
     * misuse and throws.
     *
     * @param unitPath root-relative slash-separated source path
     * @param text complete packet source text
     * @param basePackage validated base Java package
     * @return finished compilation with output or diagnostics
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code basePackage} is not a qualified Java name
     */
    @NotNull
    public static Compilation compile(@NotNull final String unitPath, @NotNull final String text,
                                      @NotNull final String basePackage) {
        Objects.requireNonNull(unitPath, "unitPath");
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(basePackage, "basePackage");
        JavaNames.requireQualifiedName(basePackage);
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of(unitPath, text));
        final Diagnostics diagnostics = LANGUAGE.newDiagnostics();
        final Translation translation = translate(
                unit, unitPath, basePackage, diagnostics, Cancellation.NONE);
        final DiagnosticList finished = diagnostics.finish();
        if (translation == null) {
            return new Compilation(finished, sources, null, null, null);
        }
        final String java = translation.java().toString();
        final String smap = SmapWriter.write(
                translation.holder() + ".java",
                translation.java().sourceMap(),
                sources,
                SmapOptions.defaults());
        return new Compilation(finished, sources, translation.javaPath(), java, smap);
    }

    // @formatter:off
    // @start region="packetTranslate"
    /**
     * Runs the one front- and middle-end path shared by in-memory and driver compilation.
     *
     * @param unit source unit to parse
     * @param unitPath root-relative slash-separated source path
     * @param basePackage generated base package
     * @param diagnostics open caller-owned collector
     * @param cancellation cooperative cancellation token
     * @return successful translation, or {@code null} when source errors stop emission
     */
    @Nullable
    static Translation translate(@NotNull final SourceUnit unit, @NotNull final String unitPath,
                                 @NotNull final String basePackage, @NotNull final Diagnostics diagnostics,
                                 @NotNull final Cancellation cancellation) {
        final ParseResult<List<Layout>> parsed = LANGUAGE.parseValue(
                unit, diagnostics, cancellation, PacketParser::new, PacketParser::file);
        final String holder = PacketJava.holderName(unitPath);
        final PipelineResult<Resolved> analyzed = PacketAnalysis.analyze(
                Objects.requireNonNullElse(parsed.value(), List.of()),
                holder,
                diagnostics,
                cancellation);
        if (analyzed.status() == PipelineStatus.STOPPED_ON_ERRORS) {
            return null;
        }
        final Resolved resolved = analyzed.outputOrThrow();
        if (diagnostics.hasErrors()) {
            return null;
        }
        final String packageName = PacketJava.packageName(basePackage, unitPath);
        return new Translation(packageName, holder, resolved, PacketJava.emit(packageName, holder, resolved));
    }
    // @end
    // @formatter:on

    /**
     * Validates a driver package option without allowing parser failures to escape.
     *
     * @param raw raw option spelling
     * @return parsed package or an actionable invalid-value result
     */
    @NotNull
    static ParsedValue<String> parsePackage(@NotNull final String raw) {
        try {
            JavaNames.requireQualifiedName(raw);
            return ParsedValue.ok(raw);
        } catch (final IllegalArgumentException _) {
            return ParsedValue.invalid("expected a Java package name such as com.acme.net");
        }
    }

    // @formatter:off
    // @start region="packetCompileUnit"
    /**
     * Compiles one driver unit and writes outputs into its transaction.
     *
     * @param context active unit compilation context
     * @return no language-specific interface value
     */
    @NotNull
    static UnitResult<Void> compileUnit(@NotNull final UnitContext<Void> context) {
        final Translation translation = translate(
                context.source(),
                context.unitId().path(),
                context.options().get(PACKAGE),
                context.diagnostics(),
                context.cancellation());
        if (translation == null) {
            return UnitResult.none();
        }
        final OutputPath javaFile = OutputPath.of(translation.javaPath());
        context.outputs().writeString(javaFile, translation.java().toString());
        context.outputs().writeString(
                OutputPath.of(translation.javaPath() + ".smap"),
                SmapWriter.write(
                        translation.holder() + ".java",
                        translation.java().sourceMap(),
                        context.sources(),
                        SmapOptions.defaults()));
        context.artifact(javaFile, OutputKind.SOURCE);
        if (context.options().get(SIZES_CLASS)) {
            emitSizesClass(
                    context,
                    translation.packageName() + "." + translation.holder() + "Sizes",
                    translation.resolved());
        }
        return UnitResult.none();
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="packetSizesClass"
    /**
     * Emits a class whose static methods return source layouts' fixed sizes.
     *
     * @param context active unit compilation context
     * @param binaryName generated class binary name
     * @param resolved resolved layouts and fixed sizes
     */
    static void emitSizesClass(@NotNull final UnitContext<Void> context, @NotNull final String binaryName,
                               @NotNull final Resolved resolved) {
        final LineMapper lines = LineMapper.direct(context.sources(), context.source().id());
        final JvmEmitResult result = JvmEmitter.defaults().emit(
                ClassDesc.of(binaryName),
                lines,
                classBuilder -> {
                    classBuilder.withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL);
                    for (final Layout layout : resolved.layouts()) {
                        classBuilder.withMethodBody(
                                "sizeOf" + JavaNames.identifier(layout.name().text()),
                                MethodTypeDesc.of(ConstantDescs.CD_int),
                                ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                                code -> {
                                    lines.mark(code, layout.nameSpan());
                                    code.loadConstant(resolved.sizes().get(layout)).ireturn();
                                });
                    }
                });
        switch (result) {
            case JvmEmitResult.Emitted(final EmittedClass emitted) -> {
                final OutputPath path = OutputPath.of(emitted.classFilePath());
                context.outputs().write(path, emitted.bytes());
                context.artifact(path, OutputKind.CLASS);
            }
            case JvmEmitResult.Failed failed -> failed.diagnostics().forEach(context.diagnostics()::emit);
        }
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="packetDriver"
    /**
     * Creates a complete reusable compiler driver for {@code .packets} sources.
     *
     * @return a new immutable driver using directory output and the standard content-addressed cache
     */
    @NotNull
    public static CompilerDriver driver() {
        return CompilerDriver.builder(CompilerIdentity.of("packets", "1.0.0", PacketCompiler.class))
                .options(OptionSet.builder()
                        .addAll(OptionSet.standard())
                        .add(PACKAGE)
                        .add(SIZES_CLASS)
                        .build())
                .sources(InputScanner.extensions(".packets"))
                .<Void>compiler(PacketCompiler::compileUnit, null)
                .output((options, workingDirectory) -> OutputTarget.directory(
                        workingDirectory.resolve(options.get(StandardOptions.OUTPUT))))
                .cache(BuildCacheFactory.standard())
                .codes(CODES)
                .build();
    }
    // @end
    // @formatter:on

    /**
     * Runs the packet compiler and exits with the driver's stable process status.
     *
     * <p>A direct invocation may use {@code packets -o build/generated --package com.acme.net src}. Maven plugin
     * arguments use the single-token form {@code <argument>--package=com.acme.net</argument>}.
     *
     * @param args raw command-line arguments
     * @throws NullPointerException if {@code args} or an element is {@code null}
     */
    public static void main(@NotNull final String[] args) {
        DriverMain.exit(driver(), args);
    }

    // @formatter:off
    // @start region="packetProvider"
    /**
     * Supplies the packet compiler to build-tool service discovery.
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
         * @return {@code packets}
         */
        @NotNull
        @Override
        public String language() {
            return "packets";
        }

        /**
         * Creates a packet compiler driver.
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
