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

package de.splatgames.aether.nodes.examples.conf;

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.kit.config.ConfigPath;
import de.splatgames.aether.nodes.kit.config.ConfigResolution;
import de.splatgames.aether.nodes.kit.config.Definition;
import de.splatgames.aether.nodes.kit.config.LayeredConfig;
import de.splatgames.aether.nodes.kit.config.ResolveOptions;
import de.splatgames.aether.nodes.kit.config.ResolvedConfig;
import de.splatgames.aether.nodes.kit.config.schema.ConfigSchema;
import de.splatgames.aether.nodes.kit.config.schema.KeyOption;
import de.splatgames.aether.nodes.kit.config.schema.ValidationOptions;
import de.splatgames.aether.nodes.kit.config.schema.ValueTypes;
import de.splatgames.aether.nodes.kit.config.value.BooleanValue;
import de.splatgames.aether.nodes.kit.config.value.ConfigValue;
import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import de.splatgames.aether.nodes.kit.config.value.StringValue;
import de.splatgames.aether.nodes.lex.literal.IntegerLiterals;
import de.splatgames.aether.nodes.lex.literal.IntegerResult;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.preprocess.directive.ConditionalKeywords;
import de.splatgames.aether.nodes.preprocess.text.ConditionEvaluators;
import de.splatgames.aether.nodes.preprocess.text.SubstitutionSyntax;
import de.splatgames.aether.nodes.preprocess.text.TextDirectiveSyntax;
import de.splatgames.aether.nodes.preprocess.text.TextDirectives;
import de.splatgames.aether.nodes.preprocess.text.TextPreprocessResult;
import de.splatgames.aether.nodes.preprocess.text.TextPreprocessor;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.resource.SourceReports;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Checks configuration files through preprocessing, resilient parsing, layering and schema validation.
 *
 * <p>The checking route recognizes line-start {@code @define}, {@code @include}, conditional directives and
 * {@code ${NAME}} substitutions. It parses the preprocessed output, maps values into section/key paths and validates a
 * required string {@code server.host} plus an integer {@code server.port} in the range 1 through 65535. The port
 * defaults to 8080. A later definition of the same path wins.
 *
 * <p>Values decode as the exact words {@code true} and {@code false}, decimal integers with optional leading minus and
 * underscore separators, or strings. An empty value is the empty string and uses the equals sign as its source site.
 * Preprocessing, lexing, parsing, language checks, resolution and validation append diagnostics in that order.
 * Malformed source and resource failures are diagnostics rather than exceptions, and returned configuration remains
 * inspectable.
 *
 * <h2>Command line</h2>
 * {@link #run(Path, Appendable)} implements {@code conf check FILE}. {@link #command(String[], Appendable, Appendable)}
 * also supports {@code conf --explain CODE}. Includes resolve relative to the checked file's directory.
 *
 * <h2>Thread safety</h2>
 * Static configuration is immutable. Each operation owns its mutable builders; callers must not share a diagnostic
 * collector concurrently.
 *
 * <h2>Performance</h2>
 * Preprocessing, parsing and the item walk are bounded by the configured source and preprocessing limits. Resolution
 * and exhaustive schema validation use the configuration kit's limits. {@link #run(Path, Appendable)} additionally
 * renders every diagnostic through the language renderer; its rendering cost depends on the reported diagnostics and
 * their source locations. Cancellation is observed by every framework phase and once per parsed file item.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ConfLanguage
 */
public final class ConfCheck {

    // @formatter:off
    // @start region="confPreprocessor"
    /**
     * Textual directive and substitution engine used by the checking route.
     */
    @NotNull
    public static final TextPreprocessor PREPROCESSOR = TextPreprocessor.builder()
            .directives(TextDirectiveSyntax.lineStart("@"))
            .directive("define", TextDirectives.define())
            .directive("include", TextDirectives.include())
            .conditionals(
                    ConditionalKeywords.of("if", "elif", "else", "endif"),
                    ConditionEvaluators.definedAndBooleans())
            .substitution(SubstitutionSyntax.delimited("${", "}").withEscape("$${"))
            .build();
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="confSchema"
    /**
     * Schema applied after entries and defaults are resolved.
     */
    @NotNull
    public static final ConfigSchema SCHEMA = ConfigSchema.builder()
            .table("server", table -> table
                    .key("host", ValueTypes.string(), KeyOption.required())
                    .key(
                            "port",
                            ValueTypes.integer(1, 65_535),
                            KeyOption.defaultValue(IntegerValue.of(8080))))
            .build();
    // @end
    // @formatter:on

    /**
     * Prevents construction of the command container.
     */
    private ConfCheck() {
    }

    /**
     * Checks one caller-owned source unit and returns its resolved configuration.
     *
     * <p>The root and every included unit must belong to the root's source map. {@code resolver} is snapshotted by the
     * preprocessor. Problems are appended to {@code diagnostics} in phase order, and the collector remains open. A
     * budget exhaustion reports {@code AN0600}; the accepted output prefix is still parsed and checked. Entries before
     * a section report {@code CF0001}. Directive tokens that survive preprocessing report {@code CF0002}.
     *
     * <p>A partial configuration produced after cancellation is never validated or returned. The shared cancellation
     * exception propagates while the diagnostic collector remains open.
     *
     * @param root the physical root source unit
     * @param resolver the include resolver
     * @param budget the preprocessing step and output budget
     * @param diagnostics the open collector receiving every phase's diagnostics
     * @param cancellation the cooperative cancellation signal
     * @return the resolved configuration, including the schema port default
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if {@code diagnostics} is finished or joined
     * @throws CancelledException if cancellation is observed in any phase
     */
    @NotNull
    public static ResolvedConfig check(@NotNull final SourceUnit root,
            @NotNull final ResourceResolver resolver,
            @NotNull final Budget budget,
            @NotNull final Diagnostics diagnostics,
            @NotNull final Cancellation cancellation
    ) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(resolver, "resolver");
        Objects.requireNonNull(budget, "budget");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(cancellation, "cancellation");
        requireOpenDiagnostics(diagnostics);

        // @formatter:off
        // @start region="confCheckExpand"
        final TextPreprocessResult expanded = PREPROCESSOR.run(PreprocessRequest.of(root, diagnostics)
                .withResolver(resolver)
                .withBudget(budget)
                .withCancellation(cancellation));
        final SyntaxTree tree = ConfLanguage.LANGUAGE.parse(expanded.output(), diagnostics, cancellation);
        final LayeredConfig.Builder config = LayeredConfig.builder().defineAll(SCHEMA.defaults());
        // @end
        // @formatter:on
        String section = null;
        for (final ConfViews.Item item : ConfViews.ConfFile.TYPE.require(tree.root()).items()) {
            cancellation.checkCancelled();
            switch (item) {
                case ConfViews.Header header -> {
                    final SyntaxToken name = header.name();
                    section = name == null ? null : name.text();
                }
                case ConfViews.Entry entry -> {
                    final SyntaxToken key = entry.key();
                    final SyntaxToken assign = entry.assign();
                    if (key == null || assign == null) {
                        continue;
                    }
                    if (section == null) {
                        diagnostics.error(
                                ConfCodes.ENTRY_OUTSIDE_SECTION,
                                key.span(),
                                Arg.code("key", key.text()));
                        continue;
                    }
                    final SyntaxToken value = entry.value();
                    config.define(Definition.builder(
                                    ConfigPath.of(section, key.text()),
                                    value == null ? StringValue.of("") : literal(value.text()))
                            .site(entry.syntax().span())
                            .keySite(key.span())
                            .valueSite(value == null ? assign.span() : value.span())
                            .build());
                }
                case ConfViews.Directive directive -> {
                    final SyntaxToken token = directive.token();
                    if (token != null) {
                        final ErrorReported _ = diagnostics.build(
                                        ConfCodes.UNPROCESSED_DIRECTIVE,
                                        token.span(),
                                        ConfCodes.UNPROCESSED_DIRECTIVE.message(
                                                Arg.code("directive", token.text())))
                                .help("a directive starts its own line: "
                                        + "@define, @include, @if, @elif, @else, @endif")
                                .emitError();
                    }
                }
            }
        }
        // @formatter:off
        // @start region="confCheckValidate"
        final ConfigResolution resolution = config.build().resolve(
                ResolveOptions.defaults(), diagnostics, cancellation);
        if (resolution.completion() == ConfigResolution.Completion.CANCELLED) {
            throw CancelledException.shared();
        }
        final ResolvedConfig resolved = resolution.config();
        SCHEMA.validate(resolved, ValidationOptions.exhaustive(), diagnostics, cancellation);
        return resolved;
        // @end
        // @formatter:on
    }

    // @formatter:off
    // @start region="confRun"
    /**
     * Checks a file and renders its diagnostics in the language's human format.
     *
     * <p>The root is displayed using {@code file.toString()}. Included files are loaded from a snapshot of the root's
     * absolute parent directory and display their absolute paths. Loading strips a supported byte-order mark. Source,
     * include and validation failures return status one; a valid file returns zero.
     *
     * @param file the physical root file
     * @param err the diagnostic destination
     * @return {@code 0} without errors, otherwise {@code 1}
     * @throws NullPointerException if an argument is {@code null}
     * @throws IOException if writing to {@code err} fails
     */
    public static int run(@NotNull final Path file, @NotNull final Appendable err) throws IOException {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(err, "err");
        final SourceMap sources = SourceMap.create(ConfLanguage.LANGUAGE.sourceLimits());
        final Diagnostics diagnostics = ConfLanguage.LANGUAGE.newDiagnostics();
        switch (ConfLanguage.LANGUAGE.loader().load(file)) {
            case LoadResult.Loaded loaded -> {
                final Path real = file.toRealPath();
                check(
                        sources.addRoot(loaded.text(), ResourceId.file(real)),
                        ResourceResolvers.snapshot(ResourceResolvers.directory(
                                Objects.requireNonNull(real.getParent()))),
                        Budget.defaults(),
                        diagnostics,
                        Cancellation.NONE);
            }
            case LoadResult.Failed failed -> SourceReports.loadFailed(diagnostics, failed.problem(), null);
        }
        final DiagnosticList result = diagnostics.finish();
        ConfLanguage.LANGUAGE.render(result, sources, err);
        return result.hasErrors() ? 1 : 0;
    }
    // @end
    // @formatter:on

    /**
     * Writes the explanation resource for one registered diagnostic code.
     *
     * <p>Lookup is case-insensitive. An unknown code writes {@code unknown diagnostic code ID}; a known code without an
     * explanation writes {@code no explanation for ID}. Both failure messages end with a line feed.
     *
     * @param id the diagnostic identifier to look up
     * @param out the explanation destination
     * @return {@code 0} when an explanation was written, otherwise {@code 1}
     * @throws NullPointerException if an argument is {@code null}
     * @throws IOException if writing to {@code out} fails
     */
    public static int explain(@NotNull final String id, @NotNull final Appendable out) throws IOException {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(out, "out");
        final DiagnosticCode code = ConfLanguage.LANGUAGE.codes().find(id);
        final String explanation = code == null ? null : code.space().explanation(code);
        if (explanation == null) {
            if (code == null) {
                out.append("unknown diagnostic code ").append(id).append('\n');
            } else {
                out.append("no explanation for ").append(code.id()).append('\n');
            }
            return 1;
        }
        out.append(explanation);
        return 0;
    }

    /**
     * Dispatches the configuration example command line without terminating the VM.
     *
     * <p>Exactly {@code check FILE} and {@code --explain CODE} are accepted. Other argument shapes write one usage line
     * to {@code err} and return status two.
     *
     * @param args command-line arguments
     * @param out standard-output destination for explanations
     * @param err standard-error destination for diagnostics and usage
     * @return {@code 0} on success, {@code 1} on checked or explanation errors, or {@code 2} for invalid usage
     * @throws NullPointerException if an argument is {@code null}
     * @throws InvalidPathException if the file spelling cannot be represented as a platform path
     * @throws IOException if writing output fails
     */
    public static int command(@NotNull final String[] args, @NotNull final Appendable out,
                              @NotNull final Appendable err) throws IOException {
        Objects.requireNonNull(args, "args");
        Objects.requireNonNull(out, "out");
        Objects.requireNonNull(err, "err");
        if (args.length == 2 && "check".equals(args[0])) {
            return run(Path.of(args[1]), err);
        }
        if (args.length == 2 && "--explain".equals(args[0])) {
            return explain(args[1], out);
        }
        err.append("usage: conf check FILE | conf --explain CODE\n");
        return 2;
    }

    /**
     * Runs the command-line example and terminates with its status.
     *
     * @param args command-line arguments
     * @throws NullPointerException if {@code args} is {@code null}
     * @throws InvalidPathException if a checked file spelling cannot be represented as a platform path
     * @throws IOException if writing output fails
     */
    public static void main(@NotNull final String[] args) throws IOException {
        Objects.requireNonNull(args, "args");
        System.exit(command(args, System.out, System.err));
    }

    /**
     * Requires a collector that can still receive diagnostics.
     *
     * <p>The lifecycle queries remain side-effect free. {@link Diagnostics#errorCount()} distinguishes a joined child,
     * while {@link Diagnostics#isFinished()} distinguishes a completed root.
     *
     * @param diagnostics the collector to validate
     * @throws NullPointerException if {@code diagnostics} is {@code null}
     * @throws IllegalStateException if {@code diagnostics} is finished or joined
     */
    static void requireOpenDiagnostics(@NotNull final Diagnostics diagnostics) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        if (diagnostics.isFinished()) {
            throw new IllegalStateException("diagnostics is finished");
        }
        diagnostics.errorCount();
    }

    /**
     * Decodes one configuration value as boolean, decimal integer or string.
     *
     * <p>Booleans are exact and case-sensitive. Decimal integers accept underscores between digits and an optional
     * leading minus. A malformed or overflowing integer spelling remains a string; in particular,
     * {@code -9223372036854775808} remains a string because its unsigned magnitude does not fit the decoder's signed
     * range.
     *
     * @param text the complete value text, including an empty string
     * @return the immutable decoded value
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    static ConfigValue literal(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        if ("true".equals(text)) {
            return BooleanValue.of(true);
        }
        if ("false".equals(text)) {
            return BooleanValue.of(false);
        }
        final boolean negative = text.startsWith("-");
        return switch (IntegerLiterals.parseLong(text, negative ? 1 : 0, text.length(), 10, '_', false)) {
            case IntegerResult.Value(final long bits) -> IntegerValue.of(negative ? -bits : bits);
            case IntegerResult.Overflow _, IntegerResult.Malformed _ -> StringValue.of(text);
        };
    }
}
