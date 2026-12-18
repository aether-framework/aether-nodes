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

package de.splatgames.aether.nodes;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.ControlCodes;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.code.CodeRegistry;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.render.DiagnosticRenderer;
import de.splatgames.aether.nodes.diagnostic.render.HumanRenderer;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.diagnostic.report.ReportingCodes;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindRegistry;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.lex.LexCodes;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.parse.GrammarException;
import de.splatgames.aether.nodes.parse.InputStatus;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.ParseCodes;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.Parsing;
import de.splatgames.aether.nodes.parse.SyntaxSink;
import de.splatgames.aether.nodes.parse.TreeMode;
import de.splatgames.aether.nodes.pipeline.PipelineCodes;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceLimitException;
import de.splatgames.aether.nodes.source.SourceLimits;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.SourceCodes;
import de.splatgames.aether.nodes.source.resource.SourceReports;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxCodes;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.TriviaPolicy;
import de.splatgames.aether.nodes.syntax.green.GreenTreeSink;
import de.splatgames.aether.nodes.tree.TreeCodes;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Composes a language's lexer, parser entry, tree sink, diagnostics and source handling behind one reusable facade.
 *
 * <p>A language definition is configured once with {@link #builder(String, Vocabulary, Lexer)}. Level-one operations
 * create a fresh source lineage and diagnostics collector, finish the collector and return every useful artifact in a
 * {@link LanguageResult}. Level-two operations accept caller-owned units, collectors and cancellation and leave the
 * collector open for a larger compilation.
 *
 * <h2>Tree usage</h2>
 * A tree language supplies one root kind and a grammar factory. The facade owns the outer root marker, so the entry
 * consumes only the root's contents:
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=facadeParse :
 * final LanguageResult<SyntaxTree> result = TINY.parse("a + b");
 * if (result.hasErrors()) {
 *     result.printDiagnostics();
 * }
 * final SyntaxTree tree = result.valueOrThrow();
 * return SyntaxDump.indented(tree.root());
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Equivalent building blocks</h2>
 * The facade delegates to the same public tokenizer, parser driver, event replay and diagnostics collector available to
 * applications that need direct composition:
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=handComposedParse :
 * final SourceMap sources = SourceMap.create();
 * final SourceUnit unit = sources.addRoot(SourceText.of("<input>", "a + b"));
 * final Diagnostics diagnostics = Diagnostics.create();
 * final TokenBuffer tokens = Tokenizer.tokenize(unit, KINDS.vocabulary(), LEXER);
 * final ParseResult<Void> parsed = Parsing.parseTree(
 *         tokens, kind(TinyKind.ROOT), ParseOptions.tree(), diagnostics,
 *         TinyGrammar::new, TinyGrammar::file);
 * final SyntaxTree tree = parsed.replay(GreenTreeSink.builder(tokens).build());
 * diagnostics.finish();
 * return SyntaxDump.indented(tree.root());
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Value usage</h2>
 * A language without a tree entry remains useful for evaluators and other value parsers. Grammar and entry types are
 * inferred per call rather than becoming parameters of the language object:
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=valueLanguage :
 * final LanguageResult<Long> result = VALUES.parseValue(
 *         "1 + 2", ValueGrammar::new, ValueGrammar::expression);
 * return result.valueOrThrow();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Composition contract</h2>
 * {@link #parse(String)} and the other level-one methods always use {@link Cancellation#NONE}, regardless of a
 * cancellation object retained by configured lexer or parser options. Callers that need cancellation use
 * {@link #tokenize(SourceUnit, Cancellation)}, {@link #parse(SourceUnit, Diagnostics, Cancellation)} or
 * {@link #parseValue(SourceUnit, Diagnostics, Cancellation, Function, Function)}. The
 * {@link #parse(SourceUnit, Diagnostics, Cancellation, Function)} and
 * {@link #parse(TokenBuffer, Diagnostics, Cancellation, Function)} overloads replay into a caller-created syntax sink.
 * Lexer diagnostics are forwarded by the parser exactly once and precede parser diagnostics. Tree replay uses a
 * parser-relexed replacement buffer when one exists.
 *
 * <p>Malformed source, loading failures and configured source limits become diagnostics. Exceptions identify API
 * misuse, a user callback failure or a grammar defect under a throwing test policy. A tree call requires a configured
 * tree entry. Value calls ignore the configured parser tree mode and always select {@link TreeMode#NONE}; tree calls
 * always select {@link TreeMode#EVENTS}.
 *
 * <h2>Diagnostics and rendering</h2>
 * {@link #codes()} contains every core diagnostic code plus declarations registered through
 * {@link Builder#codes(Class)}. The default deterministic renderer uses ASCII glyphs, no colour and a footer. Result
 * printing uses a terminal-oriented renderer, while explicit rendering remains deterministic. Supplying a custom
 * renderer uses that renderer for both forms.
 *
 * <h2>Identity and thread safety</h2>
 * Instances use identity equality. Configuration is immutable and operations retain no per-call state. Concurrent use
 * is safe when the configured lexer, grammar factories, trivia policy and custom renderer satisfy their own sharing
 * contracts. A builder is mutable and confined to one thread.
 *
 * <h2>Performance</h2>
 * In-memory level-one calls are linear in source UTF-16 length, token count, parser events and retained diagnostics.
 * Level-two methods expose the same underlying operations without an additional traversal.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LanguageResult
 * @see Builder
 * @see Parsing
 */
public final class Language {

    /**
     * Shared deterministic registry containing every framework diagnostic code available in core.
     */
    @NotNull
    private static final CodeRegistry FRAMEWORK_CODES = frameworkCodes();

    /**
     * Human-readable language name retained verbatim after blank validation.
     */
    @NotNull
    private final String name;

    /**
     * Complete token and parser vocabulary.
     */
    @NotNull
    private final Vocabulary vocabulary;

    /**
     * Stateless or externally synchronized scanner callback.
     */
    @NotNull
    private final Lexer lexer;

    /**
     * Optional typed grammar entry captured without an unchecked cast.
     */
    @Nullable
    private final TreeEntry<?> tree;

    /**
     * Lexer options exposed to callers and copied with call-specific cancellation.
     */
    @NotNull
    private final LexOptions lexOptions;

    /**
     * Event-mode parser options derived from the configured value.
     */
    @NotNull
    private final ParseOptions treeOptions;

    /**
     * Value-mode parser options derived from the configured value.
     */
    @NotNull
    private final ParseOptions valueOptions;

    /**
     * Parser options exactly as configured for introspection and copying.
     */
    @NotNull
    private final ParseOptions parseOptions;

    /**
     * Policy that attaches raw trivia during green-tree replay.
     */
    @NotNull
    private final TriviaPolicy triviaPolicy;

    /**
     * Complete framework and language code registry.
     */
    @NotNull
    private final CodeRegistry codes;

    /**
     * Language code constants in registration order for exact builder copying.
     */
    @NotNull
    private final List<DiagnosticCode> languageCodes;

    /**
     * First non-empty language code enum's space, or {@code null}.
     */
    @Nullable
    private final CodeSpace codeSpace;

    /**
     * Policy applied to each private or caller-requested collector.
     */
    @NotNull
    private final DiagnosticPolicy diagnosticPolicy;

    /**
     * Deterministic or user-supplied renderer used by explicit rendering.
     */
    @NotNull
    private final DiagnosticRenderer renderer;

    /**
     * Terminal-oriented renderer used only when the framework renderer is selected.
     */
    @Nullable
    private final HumanRenderer consoleRenderer;

    /**
     * Explain-command prefix retained for builder round trips.
     */
    @Nullable
    private final String explainCommand;

    /**
     * Blocking source loader used by {@link #parseFile(Path)}.
     */
    @NotNull
    private final SourceLoader loader;

    /**
     * Limits applied to every level-one source lineage.
     */
    @NotNull
    private final SourceLimits sourceLimits;

    /**
     * Freezes one validated builder and its derived collaborators.
     *
     * @param builder the reusable configuration source
     * @param codes the already validated complete code registry
     * @param renderer the explicit deterministic renderer
     * @param consoleRenderer the terminal renderer, or {@code null} for a custom renderer
     */
    private Language(@NotNull final Builder builder, @NotNull final CodeRegistry codes,
                     @NotNull final DiagnosticRenderer renderer, @Nullable final HumanRenderer consoleRenderer) {
        this.name = builder.name;
        this.vocabulary = builder.vocabulary;
        this.lexer = builder.lexer;
        this.tree = builder.tree;
        this.lexOptions = builder.lexOptions;
        this.parseOptions = builder.parseOptions;
        this.treeOptions = builder.parseOptions.withTreeMode(TreeMode.EVENTS);
        this.valueOptions = builder.parseOptions.withTreeMode(TreeMode.NONE);
        this.triviaPolicy = builder.triviaPolicy;
        this.codes = codes;
        this.languageCodes = List.copyOf(builder.languageCodes);
        this.codeSpace = builder.codeSpace;
        this.diagnosticPolicy = builder.diagnosticPolicy;
        this.renderer = renderer;
        this.consoleRenderer = consoleRenderer;
        this.explainCommand = builder.explainCommand;
        this.loader = builder.loader;
        this.sourceLimits = builder.sourceLimits;
    }

    /**
     * Starts a language builder from an already assembled vocabulary.
     *
     * @param name the non-blank language name
     * @param vocabulary the complete token and node vocabulary
     * @param lexer the scanner callback
     * @return a new mutable builder carrying framework defaults
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _, _ -> new", pure = true)
    public static Builder builder(@NotNull final String name, @NotNull final Vocabulary vocabulary,
                                  @NotNull final Lexer lexer) {
        return new Builder(name, vocabulary, lexer);
    }

    /**
     * Starts a language builder from an enum declaration mapping.
     *
     * <p>The mapping's cached vocabulary is used by identity. Required EOF, error-token and error-node roles are
     * validated by {@link EnumKinds#vocabulary()}.
     *
     * @param <E> the language declaration enum
     * @param name the non-blank language name
     * @param kinds the enum-to-kind mapping
     * @param lexer the scanner callback
     * @return a new mutable builder carrying framework defaults
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank
     * @throws IllegalStateException if required vocabulary roles are missing or duplicated
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _, _ -> new", pure = true)
    public static <E extends Enum<E> & KindDeclaration> Builder builder(@NotNull final String name,
            @NotNull final EnumKinds<E> kinds,
            @NotNull final Lexer lexer) {
        Objects.requireNonNull(kinds, "kinds");
        return builder(name, kinds.vocabulary(), lexer);
    }

    /**
     * Copies every configured setting into an independent reusable builder.
     *
     * <p>Language code constants retain registration order. An explain command is retained even when a custom renderer
     * currently makes it inactive.
     *
     * @return a new mutable builder
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "-> new", pure = true)
    public Builder toBuilder() {
        final Builder builder = new Builder(this.name, this.vocabulary, this.lexer);
        builder.tree = this.tree;
        builder.lexOptions = this.lexOptions;
        builder.parseOptions = this.parseOptions;
        builder.triviaPolicy = this.triviaPolicy;
        builder.languageCodes.addAll(this.languageCodes);
        builder.codeSpace = this.codeSpace;
        builder.diagnosticPolicy = this.diagnosticPolicy;
        builder.renderer = this.consoleRenderer == null ? this.renderer : null;
        builder.explainCommand = this.explainCommand;
        builder.loader = this.loader;
        builder.sourceLimits = this.sourceLimits;
        return builder;
    }

    /**
     * Returns the configured language name.
     *
     * @return the non-blank name supplied to the builder
     */
    @NotNull
    @Contract(pure = true)
    public String name() {
        return this.name;
    }

    /**
     * Returns the vocabulary shared by tokenization and parsing.
     *
     * @return the exact configured vocabulary
     */
    @NotNull
    @Contract(pure = true)
    public Vocabulary vocabulary() {
        return this.vocabulary;
    }

    /**
     * Returns the kind registry that owns every vocabulary kind.
     *
     * @return {@code vocabulary().registry()}
     */
    @NotNull
    @Contract(pure = true)
    public KindRegistry registry() {
        return this.vocabulary.registry();
    }

    /**
     * Returns the configured scanner callback.
     *
     * @return the exact configured lexer
     */
    @NotNull
    @Contract(pure = true)
    public Lexer lexer() {
        return this.lexer;
    }

    /**
     * Returns lexer settings before call-specific cancellation replacement.
     *
     * @return the exact configured immutable options
     */
    @NotNull
    @Contract(pure = true)
    public LexOptions lexOptions() {
        return this.lexOptions;
    }

    /**
     * Returns parser settings before tree-mode and call-specific cancellation replacement.
     *
     * @return the exact configured immutable options
     */
    @NotNull
    @Contract(pure = true)
    public ParseOptions parseOptions() {
        return this.parseOptions;
    }

    /**
     * Returns the policy used to split raw trivia runs during tree replay.
     *
     * @return the exact configured policy
     */
    @NotNull
    @Contract(pure = true)
    public TriviaPolicy triviaPolicy() {
        return this.triviaPolicy;
    }

    /**
     * Returns the driver-owned root kind for tree calls.
     *
     * @return the configured node kind, or {@code null} for a value-only language
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxKind rootKind() {
        return this.tree == null ? null : this.tree.root();
    }

    /**
     * Reports whether tree parsing is configured.
     *
     * @return {@code true} when tree entry points may be called
     */
    @Contract(pure = true)
    public boolean hasTreeEntry() {
        return this.tree != null;
    }

    /**
     * Returns the first registered non-empty language code enum's space.
     *
     * @return the first language-owned space, or {@code null} when no language code was registered
     */
    @Nullable
    @Contract(pure = true)
    public CodeSpace codeSpace() {
        return this.codeSpace;
    }

    /**
     * Returns the complete immutable framework and language diagnostic registry.
     *
     * @return codes sorted by id and spaces sorted by key
     */
    @NotNull
    @Contract(pure = true)
    public CodeRegistry codes() {
        return this.codes;
    }

    /**
     * Returns the reporting policy applied to newly created collectors.
     *
     * @return the exact configured immutable policy
     */
    @NotNull
    @Contract(pure = true)
    public DiagnosticPolicy diagnosticPolicy() {
        return this.diagnosticPolicy;
    }

    /**
     * Returns the renderer used by explicit string and appendable rendering.
     *
     * @return the configured custom renderer or deterministic framework renderer
     */
    @NotNull
    @Contract(pure = true)
    public DiagnosticRenderer renderer() {
        return this.renderer;
    }

    /**
     * Returns the source loader used by file entry points.
     *
     * @return the exact configured immutable loader
     */
    @NotNull
    @Contract(pure = true)
    public SourceLoader loader() {
        return this.loader;
    }

    /**
     * Returns finite source-lineage limits used by level-one calls.
     *
     * @return the exact configured immutable limits
     */
    @NotNull
    @Contract(pure = true)
    public SourceLimits sourceLimits() {
        return this.sourceLimits;
    }

    /**
     * Parses in-memory source named {@code <input>} into a lossless syntax tree.
     *
     * <p>A leading U+FEFF remains ordinary input because no byte decoder is involved. Use {@link #parseFile(Path)} for
     * byte-order-mark handling. Malformed text, including lone surrogates, returns diagnostics and a lossless tree.
     *
     * @param text the complete source contents
     * @return a finished result with its private source lineage
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalStateException if no tree entry is configured
     * @throws GrammarException if a throwing grammar-bug policy is configured
     * @throws RuntimeException if lexer, grammar, entry or trivia-policy user code throws
     */
    @NotNull
    @CheckReturnValue
    public LanguageResult<SyntaxTree> parse(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        return this.parse(SourceText.of("<input>", text));
    }

    /**
     * Parses named in-memory source into a lossless syntax tree.
     *
     * <p>The name is retained verbatim and may be empty. The text is not inspected for or stripped of a byte-order
     * mark.
     *
     * @param name the source display name, including an empty name
     * @param text the complete source contents
     * @return a finished result with its private source lineage
     * @throws NullPointerException if {@code name} or {@code text} is {@code null}
     * @throws IllegalStateException if no tree entry is configured
     * @throws GrammarException if a throwing grammar-bug policy is configured
     * @throws RuntimeException if lexer, grammar, entry or trivia-policy user code throws
     */
    @NotNull
    @CheckReturnValue
    public LanguageResult<SyntaxTree> parse(@NotNull final String name, @NotNull final String text) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(text, "text");
        return this.parse(SourceText.of(name, text));
    }

    /**
     * Parses immutable in-memory source into a lossless syntax tree.
     *
     * <p>The returned lineage contains one root unless a source limit rejects the text. A rejection is reported as
     * {@code AN0010}-{@code AN0015}; then unit, tokens and value are absent and status is
     * {@link InputStatus#INVALID}.
     *
     * @param text the named immutable source
     * @return a finished result with its private source lineage
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalStateException if no tree entry is configured
     * @throws GrammarException if a throwing grammar-bug policy is configured
     * @throws RuntimeException if lexer, grammar, entry or trivia-policy user code throws
     */
    @NotNull
    @CheckReturnValue
    public LanguageResult<SyntaxTree> parse(@NotNull final SourceText text) {
        Objects.requireNonNull(text, "text");
        final TreeEntry<?> selectedTree = this.requireTree();
        final SourceMap sources = SourceMap.create(this.sourceLimits);
        final Diagnostics diagnostics = this.newDiagnostics();
        final SourceUnit unit;
        try {
            unit = sources.addRoot(text);
        } catch (final SourceLimitException failure) {
            SourceReports.limitExceeded(diagnostics, failure);
            return this.failedResult(sources, diagnostics);
        }
        return this.parseTreeLevelOne(selectedTree, sources, unit, diagnostics);
    }

    /**
     * Loads and parses a default-file-system path into a lossless syntax tree.
     *
     * <p>The path identity is validated before I/O. Loading failures produce {@code AN0001}-{@code AN0004} or
     * {@code AN0006}; source size failures produce {@code AN0002}. A loader configured to replace malformed input
     * emits warning {@code AN0005} and continues. A {@link LoadResult.Failed#replacement()} is deliberately not parsed
     * by this level-one operation.
     *
     * @param file the default-provider path to load
     * @return a finished result; unit, tokens and value are absent when loading fails
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if {@code file} is not a supported default-file-system path
     * @throws IllegalStateException if no tree entry is configured
     * @throws GrammarException if a throwing grammar-bug policy is configured
     * @throws RuntimeException if lexer, grammar, entry or trivia-policy user code throws
     */
    @NotNull
    @Blocking
    @CheckReturnValue
    public LanguageResult<SyntaxTree> parseFile(@NotNull final Path file) {
        Objects.requireNonNull(file, "file");
        final ResourceId resource = ResourceId.file(file);
        final TreeEntry<?> selectedTree = this.requireTree();
        final SourceMap sources = SourceMap.create(this.sourceLimits);
        final Diagnostics diagnostics = this.newDiagnostics();
        final LoadResult loadedResult = this.loader.load(file);
        return switch (loadedResult) {
            case LoadResult.Failed failed -> {
                SourceReports.loadFailed(diagnostics, failed.problem(), null);
                yield this.failedResult(sources, diagnostics);
            }
            case LoadResult.Loaded loaded -> {
                SourceReports.loaded(diagnostics, loaded, null);
                final SourceUnit unit;
                try {
                    unit = sources.addRoot(loaded.text(), resource);
                } catch (final SourceLimitException failure) {
                    SourceReports.limitExceeded(diagnostics, failure);
                    yield this.failedResult(sources, diagnostics);
                }
                yield this.parseTreeLevelOne(selectedTree, sources, unit, diagnostics);
            }
        };
    }

    /**
     * Parses in-memory source named {@code <input>} with a call-specific value grammar.
     *
     * <p>Tree mode in configured parser options is ignored. A null entry result is retained and
     * {@link LanguageResult#valueOrThrow()} distinguishes diagnostic failure from a missing value without an error.
     *
     * @param <P> the grammar object type
     * @param <T> the entry result type
     * @param text the complete source contents
     * @param grammar the grammar factory receiving the parser
     * @param entry the value-producing entry rule
     * @return a finished value result with its private source lineage
     * @throws NullPointerException if an argument is {@code null}
     * @throws GrammarException if a throwing grammar-bug policy is configured
     * @throws RuntimeException if lexer, grammar or entry user code throws
     */
    @NotNull
    @CheckReturnValue
    public <P, T> LanguageResult<T> parseValue(@NotNull final String text,
            @NotNull final Function<? super Parser, ? extends P> grammar,
            @NotNull final Function<? super P, ? extends @Nullable T> entry) {
        Objects.requireNonNull(text, "text");
        return this.parseValue(SourceText.of("<input>", text), grammar, entry);
    }

    /**
     * Parses immutable source with a call-specific value grammar.
     *
     * <p>A source-limit rejection becomes {@code AN0010}-{@code AN0015} with absent unit, tokens and value. User code
     * exceptions propagate unchanged and no result is produced.
     *
     * @param <P> the grammar object type
     * @param <T> the entry result type
     * @param text the named immutable source
     * @param grammar the grammar factory receiving the parser
     * @param entry the value-producing entry rule
     * @return a finished value result with its private source lineage
     * @throws NullPointerException if an argument is {@code null}
     * @throws GrammarException if a throwing grammar-bug policy is configured
     * @throws RuntimeException if lexer, grammar or entry user code throws
     */
    @NotNull
    @CheckReturnValue
    public <P, T> LanguageResult<T> parseValue(@NotNull final SourceText text,
            @NotNull final Function<? super Parser, ? extends P> grammar,
            @NotNull final Function<? super P, ? extends @Nullable T> entry) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(grammar, "grammar");
        Objects.requireNonNull(entry, "entry");
        final SourceMap sources = SourceMap.create(this.sourceLimits);
        final Diagnostics diagnostics = this.newDiagnostics();
        final SourceUnit unit;
        try {
            unit = sources.addRoot(text);
        } catch (final SourceLimitException failure) {
            SourceReports.limitExceeded(diagnostics, failure);
            return this.failedResult(sources, diagnostics);
        }
        return this.parseValueLevelOne(sources, unit, diagnostics, grammar, entry);
    }

    /**
     * Tokenizes one caller-owned source unit with explicit cancellation.
     *
     * <p>The language's configured cancellation is replaced rather than combined. The returned buffer contains lexer
     * diagnostics; a later parser call forwards them into its supplied collector.
     *
     * @param unit the source unit to scan
     * @param cancellation the source checked during scanning
     * @return a new immutable token buffer
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the configured range is outside the unit or initial modes exceed their limit
     * @throws IllegalStateException if the unit can no longer materialize its text
     * @throws CancelledException if cancellation is observed
     * @throws RuntimeException if lexer user code throws
     */
    @NotNull
    @CheckReturnValue
    public TokenBuffer tokenize(@NotNull final SourceUnit unit, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(cancellation, "cancellation");
        return Tokenizer.tokenize(
                unit, this.vocabulary, this.lexer, this.lexOptions.withCancellation(cancellation));
    }

    /**
     * Tokenizes and tree-parses one caller-owned unit without finishing the supplied collector.
     *
     * @param unit the source unit to tokenize and parse
     * @param diagnostics the open caller-owned collector
     * @param cancellation the source checked by tokenization, parsing and replay
     * @return a lossless tree attached to {@code unit.id()}
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if lexer range or modes are invalid
     * @throws IllegalStateException if no tree entry is configured or the unit cannot materialize its text
     * @throws CancelledException if cancellation is observed
     * @throws GrammarException if a throwing grammar-bug policy is configured
     * @throws RuntimeException if lexer, grammar, entry or trivia-policy user code throws
     */
    @NotNull
    @CheckReturnValue
    public SyntaxTree parse(@NotNull final SourceUnit unit, @NotNull final Diagnostics diagnostics,
                            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(cancellation, "cancellation");
        return this.parse(this.tokenize(unit, cancellation), diagnostics, cancellation);
    }

    /**
     * Tokenizes and event-parses one caller-owned unit, then replays into a caller-created syntax sink.
     *
     * <p>The factory is invoked exactly once after parsing with the effective token buffer, including a parser-relexed
     * replacement. The configured trivia policy is not applied: replay forwards trivia through
     * {@link SyntaxSink#trivia(int)}. Lexer and parser diagnostics are forwarded into {@code diagnostics} before the
     * factory runs, and the collector remains open. A reporting-policy grammar abort replays its lossless
     * global-failure
     * event stream. Exceptions from the factory or sink propagate after already forwarded diagnostics remain collected.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=languageSink :
     * final Diagnostics diagnostics = TINY.newDiagnostics();
     * final Integer count = TINY.parse(
     *         unit, diagnostics, Cancellation.NONE, tokens -> new NodeCounter());
     * return count;
     * }
     * <!-- @formatter:on -->
     *
     * <p>Work is linear in source length, token count and event count, plus the sink's work. Cancellation is checked
     * during tokenization, parsing and replay.
     *
     * @param <R> the non-null sink result type
     * @param unit the source unit to tokenize and parse
     * @param diagnostics the open caller-owned collector
     * @param cancellation the source checked by tokenization, parsing and replay
     * @param sink the factory receiving the effective tokens and returning a fresh sink
     * @return the non-null result of the sink's {@link SyntaxSink#finish()}
     * @throws NullPointerException if an argument, factory result or sink finish result is {@code null}
     * @throws IllegalArgumentException if lexer range or modes are invalid, or the tokenized buffer is foreign
     * @throws IllegalStateException if no tree entry is configured or the unit cannot materialize its text
     * @throws CancelledException if cancellation is observed
     * @throws GrammarException if a throwing grammar-bug policy is configured
     * @throws RuntimeException if lexer, grammar, entry, sink-factory or sink user code throws
     */
    @NotNull
    @CheckReturnValue
    public <R> R parse(@NotNull final SourceUnit unit, @NotNull final Diagnostics diagnostics,
            @NotNull final Cancellation cancellation,
            @NotNull final Function<? super TokenBuffer, ? extends SyntaxSink<? extends R>> sink) {
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(cancellation, "cancellation");
        Objects.requireNonNull(sink, "sink");
        return this.parse(this.tokenize(unit, cancellation), diagnostics, cancellation, sink);
    }

    /**
     * Tree-parses one caller-owned whole-file token buffer without finishing the supplied collector.
     *
     * <p>The buffer must use the identical kind registry as the language. A parser-relexed replacement becomes the
     * tree sink's input so event token indices and spellings stay aligned. Cancellation leaves the collector open with
     * diagnostics already emitted.
     *
     * @param tokens the whole-file token buffer to parse
     * @param diagnostics the open caller-owned collector
     * @param cancellation the source checked by parsing and replay
     * @return a lossless tree attached to the effective token unit
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the buffer uses a foreign registry or starts after offset zero
     * @throws IllegalStateException if no tree entry is configured
     * @throws CancelledException if cancellation is observed
     * @throws GrammarException if a throwing grammar-bug policy is configured
     * @throws RuntimeException if grammar, entry or trivia-policy user code throws
     */
    @NotNull
    @CheckReturnValue
    public SyntaxTree parse(@NotNull final TokenBuffer tokens, @NotNull final Diagnostics diagnostics,
                            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(tokens, "tokens");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(cancellation, "cancellation");
        return this.parse(tokens, diagnostics, cancellation,
                effective -> GreenTreeSink.builder(effective)
                        .triviaPolicy(this.triviaPolicy)
                        .cancellation(cancellation)
                        .build());
    }

    /**
     * Event-parses one caller-owned whole-file token buffer and replays into a caller-created syntax sink.
     *
     * <p>The buffer must use the language's identical kind registry. The factory is invoked exactly once after parsing
     * with the effective buffer, including a parser-relexed replacement, and its sink receives the complete event
     * stream.
     * Configured green-tree trivia policy does not affect a custom sink. Diagnostics are forwarded before factory and
     * replay callbacks, and the collector remains open. A reporting-policy grammar abort supplies a lossless root whose
     * error node contains every token. Factory and sink exceptions propagate unchanged.
     *
     * <p>Work is linear in tokens and events, plus grammar and sink work. Cancellation is checked during parsing and
     * replay.
     *
     * @param <R> the non-null sink result type
     * @param tokens the whole-file token buffer to parse
     * @param diagnostics the open caller-owned collector
     * @param cancellation the source checked by parsing and replay
     * @param sink the factory receiving the effective tokens and returning a fresh sink
     * @return the non-null result of the sink's {@link SyntaxSink#finish()}
     * @throws NullPointerException if an argument, factory result or sink finish result is {@code null}
     * @throws IllegalArgumentException if the buffer uses a foreign registry
     * @throws IllegalStateException if no tree entry is configured
     * @throws CancelledException if cancellation is observed
     * @throws GrammarException if a throwing grammar-bug policy is configured
     * @throws RuntimeException if grammar, entry, sink-factory or sink user code throws
     */
    @NotNull
    @CheckReturnValue
    @SuppressWarnings("ReferenceEquality")
    public <R> R parse(@NotNull final TokenBuffer tokens, @NotNull final Diagnostics diagnostics,
            @NotNull final Cancellation cancellation,
            @NotNull final Function<? super TokenBuffer, ? extends SyntaxSink<? extends R>> sink) {
        Objects.requireNonNull(tokens, "tokens");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(cancellation, "cancellation");
        Objects.requireNonNull(sink, "sink");
        final TreeEntry<?> selectedTree = this.requireTree();
        if (tokens.vocabulary().registry() != this.registry()) {
            throw new IllegalArgumentException("token buffer belongs to a foreign kind registry");
        }
        final ParseResult<Void> result = selectedTree.run(
                tokens, this.treeOptions.withCancellation(cancellation), diagnostics);
        final TokenBuffer effective = effectiveTokens(result, tokens);
        final SyntaxSink<? extends R> created = Objects.requireNonNull(
                sink.apply(effective), "sink returned null");
        return result.replay(created, cancellation);
    }

    /**
     * Tokenizes and value-parses one caller-owned unit without finishing the supplied collector.
     *
     * <p>The raw parse result retains parser events, suppressed diagnostics and stopped position. Configured tree mode
     * is ignored and value mode is always selected.
     *
     * @param <P> the grammar object type
     * @param <T> the entry result type
     * @param unit the source unit to tokenize and parse
     * @param diagnostics the open caller-owned collector
     * @param cancellation the source checked by tokenization and parsing
     * @param grammar the grammar factory receiving the parser
     * @param entry the value-producing entry rule
     * @return the raw immutable parser result
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if lexer range or modes are invalid
     * @throws IllegalStateException if the unit can no longer materialize its text
     * @throws CancelledException if cancellation is observed
     * @throws GrammarException if a throwing grammar-bug policy is configured
     * @throws RuntimeException if lexer, grammar or entry user code throws
     */
    @NotNull
    @CheckReturnValue
    public <P, T> ParseResult<T> parseValue(@NotNull final SourceUnit unit,
            @NotNull final Diagnostics diagnostics,
            @NotNull final Cancellation cancellation,
            @NotNull final Function<? super Parser, ? extends P> grammar,
            @NotNull final Function<? super P, ? extends @Nullable T> entry) {
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(cancellation, "cancellation");
        Objects.requireNonNull(grammar, "grammar");
        Objects.requireNonNull(entry, "entry");
        final TokenBuffer tokens = this.tokenize(unit, cancellation);
        return Parsing.parse(
                tokens, this.valueOptions.withCancellation(cancellation), diagnostics, grammar, entry);
    }

    /**
     * Creates an open retaining diagnostics collector with the configured policy.
     *
     * @return a new caller-owned collector
     */
    @NotNull
    @CheckReturnValue
    @Contract("-> new")
    public Diagnostics newDiagnostics() {
        return Diagnostics.create(this.diagnosticPolicy);
    }

    /**
     * Renders a finished diagnostic list with the configured explicit renderer.
     *
     * <p>The returned text is exactly what the configured renderer emits for the complete list. The framework renderer
     * emits an empty string for an empty list, while a custom renderer may define its own empty-list output.
     *
     * @param diagnostics the ordered diagnostics to render
     * @param sources the lineage owning every diagnostic span
     * @return the configured renderer's complete deterministic output
     * @throws NullPointerException if an argument is {@code null}
     * @throws UncheckedIOException if a custom renderer reports an I/O failure while writing the string
     */
    @NotNull
    public String render(@NotNull final DiagnosticList diagnostics, @NotNull final SourceMap sources) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(sources, "sources");
        return this.renderer.renderToString(diagnostics, sources);
    }

    /**
     * Writes a finished diagnostic list with the configured explicit renderer.
     *
     * @param diagnostics the ordered diagnostics to render
     * @param sources the lineage owning every diagnostic span
     * @param out the appendable receiving complete renderer output
     * @throws NullPointerException if an argument is {@code null}
     * @throws IOException if {@code out} rejects a write
     */
    @Blocking
    public void render(@NotNull final DiagnosticList diagnostics, @NotNull final SourceMap sources,
                       @NotNull final Appendable out) throws IOException {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(out, "out");
        this.renderer.renderAll(diagnostics, sources, out);
    }

    /**
     * Returns a bounded deterministic summary without source contents or callback identity.
     *
     * @return the language name, root qualified name and registered code count
     */
    @NotNull
    @Override
    public String toString() {
        final SyntaxKind root = this.rootKind();
        return "Language[name=" + this.name + ", root="
                + (root == null ? "<none>" : root.qualifiedName())
                + ", codes=" + this.codes.codes().size() + "]";
    }

    /**
     * Selects the environment-sensitive renderer used by result printing.
     *
     * @return the terminal framework renderer or the configured custom renderer
     */
    @NotNull
    @Contract(pure = true)
    DiagnosticRenderer printRenderer() {
        return this.consoleRenderer == null ? this.renderer : this.consoleRenderer;
    }

    /**
     * Runs one level-one tree parse and captures finalized collector state.
     *
     * @param tree the already required tree entry
     * @param sources the private source lineage
     * @param unit the sole root unit
     * @param diagnostics the private open collector
     * @return a finished tree result
     */
    @NotNull
    private LanguageResult<SyntaxTree> parseTreeLevelOne(@NotNull final TreeEntry<?> tree,
            @NotNull final SourceMap sources,
            @NotNull final SourceUnit unit, @NotNull final Diagnostics diagnostics) {
        final TokenBuffer tokens = Tokenizer.tokenize(
                unit, this.vocabulary, this.lexer, this.lexOptions.withCancellation(Cancellation.NONE));
        final ParseResult<Void> parse = tree.run(
                tokens, this.treeOptions.withCancellation(Cancellation.NONE), diagnostics);
        final TokenBuffer effective = effectiveTokens(parse, tokens);
        final SyntaxTree value = this.replayTree(parse, effective, Cancellation.NONE);
        return this.finishedResult(sources, unit, effective, value, diagnostics, parse.status());
    }

    /**
     * Runs one level-one value parse and captures finalized collector state.
     *
     * @param <P> the grammar object type
     * @param <T> the entry result type
     * @param sources the private source lineage
     * @param unit the sole root unit
     * @param diagnostics the private open collector
     * @param grammar the grammar factory
     * @param entry the value-producing entry rule
     * @return a finished value result
     */
    @NotNull
    private <P, T> LanguageResult<T> parseValueLevelOne(@NotNull final SourceMap sources,
            @NotNull final SourceUnit unit,
            @NotNull final Diagnostics diagnostics,
            @NotNull final Function<? super Parser, ? extends P> grammar,
            @NotNull final Function<? super P, ? extends @Nullable T> entry) {
        final TokenBuffer tokens = Tokenizer.tokenize(
                unit, this.vocabulary, this.lexer, this.lexOptions.withCancellation(Cancellation.NONE));
        final ParseResult<T> parse = Parsing.parse(
                tokens, this.valueOptions.withCancellation(Cancellation.NONE), diagnostics, grammar, entry);
        final TokenBuffer effective = effectiveTokens(parse, tokens);
        return this.finishedResult(sources, unit, effective, parse.value(), diagnostics, parse.status());
    }

    /**
     * Replays one tree parse against its effective token buffer.
     *
     * @param parse the event-mode parse result
     * @param tokens the original or parser-relexed whole-file buffer
     * @param cancellation the replay and sink cancellation source
     * @return the complete lossless tree
     * @throws IllegalArgumentException if {@code tokens} does not begin at offset zero
     */
    @NotNull
    private SyntaxTree replayTree(@NotNull final ParseResult<Void> parse, @NotNull final TokenBuffer tokens,
                                  @NotNull final Cancellation cancellation) {
        final GreenTreeSink sink = GreenTreeSink.builder(tokens)
                .triviaPolicy(this.triviaPolicy)
                .cancellation(cancellation)
                .build();
        return parse.replay(sink, cancellation);
    }

    /**
     * Captures the parser's relexed token buffer when one was installed.
     *
     * @param parse the completed parser result
     * @param fallback the original facade-created token buffer
     * @return the effective token buffer used by parse events
     */
    @NotNull
    private static TokenBuffer effectiveTokens(@NotNull final ParseResult<?> parse,
                                                @NotNull final TokenBuffer fallback) {
        return parse.tokens() instanceof final TokenBuffer buffer ? buffer : fallback;
    }

    /**
     * Finishes one successful or malformed-input call after parsing completed.
     *
     * @param <T> the facade value type
     * @param sources the private source lineage
     * @param unit the sole root source
     * @param tokens the effective parsed tokens
     * @param value the optional grammar or tree value
     * @param diagnostics the private open collector
     * @param status the parser input classification
     * @return an immutable finished facade result
     */
    @NotNull
    private <T> LanguageResult<T> finishedResult(@NotNull final SourceMap sources, @NotNull final SourceUnit unit,
            @NotNull final TokenBuffer tokens, @Nullable final T value,
            @NotNull final Diagnostics diagnostics, @NotNull final InputStatus status) {
        final DiagnosticList list = diagnostics.finish();
        final boolean hasErrors = diagnostics.hasErrors();
        final ErrorReported proof = diagnostics.findErrorProof();
        return new LanguageResult<>(
                this, sources, unit, tokens, value, list, hasErrors, proof, status);
    }

    /**
     * Finishes one loading or source-limit failure before tokenization.
     *
     * @param <T> the absent facade value type
     * @param sources the empty private source lineage
     * @param diagnostics the collector containing the converted failure
     * @return an invalid result with absent unit, tokens and value
     */
    @NotNull
    private <T> LanguageResult<T> failedResult(@NotNull final SourceMap sources,
                                                @NotNull final Diagnostics diagnostics) {
        final DiagnosticList list = diagnostics.finish();
        final boolean hasErrors = diagnostics.hasErrors();
        final ErrorReported proof = diagnostics.findErrorProof();
        return new LanguageResult<>(
                this, sources, null, null, null, list, hasErrors, proof, InputStatus.INVALID);
    }

    /**
     * Returns the configured tree entry or reports level-one API misuse.
     *
     * @return the non-null captured tree entry
     * @throws IllegalStateException if no tree entry was configured
     */
    @NotNull
    private TreeEntry<?> requireTree() {
        if (this.tree == null) {
            throw new IllegalStateException(
                    "this language has no tree entry; use parseValue or Language.Builder.tree");
        }
        return this.tree;
    }

    /**
     * Builds the shared framework registry in stable area order.
     *
     * @return the immutable complete core registry
     */
    @NotNull
    private static CodeRegistry frameworkCodes() {
        return CodeRegistry.builder()
                .addEnum(SourceCodes.class)
                .addEnum(LexCodes.class)
                .addEnum(ParseCodes.class)
                .addEnum(SyntaxCodes.class)
                .addEnum(TreeCodes.class)
                .addEnum(PipelineCodes.class)
                .addEnum(ControlCodes.class)
                .addEnum(ReportingCodes.class)
                .build();
    }

    /**
     * Captures one tree entry together with the grammar type required by its consumer.
     *
     * @param <P> the grammar object type
     * @param root the driver-owned root node kind
     * @param grammar the grammar factory receiving a parser
     * @param entry the root-content entry rule
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record TreeEntry<P>(@NotNull SyntaxKind root,
                                @NotNull Function<? super Parser, ? extends P> grammar,
                                @NotNull Consumer<? super P> entry) {

        /**
         * Runs the typed entry without erasing its grammar object through a cast.
         *
         * @param tokens the complete token input
         * @param options the event-mode parser settings
         * @param diagnostics the open collector
         * @return the raw event parse result
         */
        @NotNull
        ParseResult<Void> run(@NotNull final TokenBuffer tokens, @NotNull final ParseOptions options,
                              @NotNull final Diagnostics diagnostics) {
            return Parsing.parseTree(tokens, this.root, options, diagnostics, this.grammar, this.entry);
        }
    }

    /**
     * Accumulates one reusable immutable language definition.
     *
     * <p>Builders are mutable, reusable and confined to one thread. {@link #build()} does not mutate accumulated state,
     * so repeated builds are independent. Calling a setter again replaces the prior setting except
     * {@link #codes(Class)}, which appends enum constants in declaration order.
     *
     * <h2>Defaults</h2>
     * Lexer and parser options use their framework defaults. Trivia uses {@link TriviaPolicy#sameLine()}, reporting
     * uses {@link DiagnosticPolicy#DEFAULT}, loading uses {@link SourceLoader#strict()}, source lineages use
     * {@link SourceLimits#defaults()} and rendering uses a deterministic {@link HumanRenderer}. No tree entry or
     * language code space exists until configured.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see Language#builder(String, Vocabulary, Lexer)
     * @see Language#toBuilder()
     */
    public static final class Builder {

        /**
         * Validated non-blank language name.
         */
        @NotNull
        private final String name;

        /**
         * Complete immutable token and parser vocabulary.
         */
        @NotNull
        private final Vocabulary vocabulary;

        /**
         * Scanner callback retained by built languages.
         */
        @NotNull
        private final Lexer lexer;

        /**
         * Optional typed tree entry.
         */
        @Nullable
        private TreeEntry<?> tree;

        /**
         * Immutable lexer options.
         */
        @NotNull
        private LexOptions lexOptions = LexOptions.defaults();

        /**
         * Immutable parser options before per-operation mode selection.
         */
        @NotNull
        private ParseOptions parseOptions = ParseOptions.defaults();

        /**
         * Trivia splitting policy used by green-tree sinks.
         */
        @NotNull
        private TriviaPolicy triviaPolicy = TriviaPolicy.sameLine();

        /**
         * Language code constants in enum registration order.
         */
        @NotNull
        private final List<DiagnosticCode> languageCodes = new ArrayList<>();

        /**
         * First non-empty language code enum's space.
         */
        @Nullable
        private CodeSpace codeSpace;

        /**
         * Collector policy retained by built languages.
         */
        @NotNull
        private DiagnosticPolicy diagnosticPolicy = DiagnosticPolicy.DEFAULT;

        /**
         * Explicit renderer, or {@code null} to build framework renderers.
         */
        @Nullable
        private DiagnosticRenderer renderer;

        /**
         * Optional command prefix applied only to framework renderers.
         */
        @Nullable
        private String explainCommand;

        /**
         * Immutable blocking source loader.
         */
        @NotNull
        private SourceLoader loader = SourceLoader.strict();

        /**
         * Immutable finite source-lineage limits.
         */
        @NotNull
        private SourceLimits sourceLimits = SourceLimits.defaults();

        /**
         * Validates the fixed language components and installs framework defaults.
         *
         * @param name the non-blank language name
         * @param vocabulary the complete vocabulary
         * @param lexer the scanner callback
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if {@code name} is blank
         */
        private Builder(@NotNull final String name, @NotNull final Vocabulary vocabulary,
                        @NotNull final Lexer lexer) {
            this.name = Objects.requireNonNull(name, "name");
            this.vocabulary = Objects.requireNonNull(vocabulary, "vocabulary");
            this.lexer = Objects.requireNonNull(lexer, "lexer");
            if (name.isBlank()) {
                throw new IllegalArgumentException("name must not be blank");
            }
        }

        /**
         * Configures the root kind, grammar factory and root-content entry for tree parsing.
         *
         * <p>The root marker is owned by the parsing driver and wraps every event produced by {@code entry}. A later
         * call replaces the complete prior tree entry.
         *
         * @param <P> the grammar object type
         * @param root a node kind owned by the language vocabulary registry
         * @param grammar the grammar factory receiving each new parser
         * @param entry the rule consuming the root contents
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if {@code root} is foreign or not a node kind
         */
        @NotNull
        @Contract(value = "_, _, _ -> this", mutates = "this")
        @SuppressWarnings("ReferenceEquality")
        public <P> Builder tree(@NotNull final SyntaxKind root,
                                @NotNull final Function<? super Parser, ? extends P> grammar,
                                @NotNull final Consumer<? super P> entry) {
            Objects.requireNonNull(root, "root");
            Objects.requireNonNull(grammar, "grammar");
            Objects.requireNonNull(entry, "entry");
            if (root.registry() != this.vocabulary.registry()) {
                throw new IllegalArgumentException("root belongs to a foreign kind registry");
            }
            if (!root.isNode()) {
                throw new IllegalArgumentException("root must be a node kind: " + root.qualifiedName());
            }
            this.tree = new TreeEntry<>(root, grammar, entry);
            return this;
        }

        /**
         * Configures a tree entry from a declaration constant registered in the language's kind registry.
         *
         * <p>The constant's declaring enum is resolved through the registry's existing binding, including when the
         * constant has a class body. Both language builder factories are supported. A later call replaces the complete
         * prior tree entry, exactly as {@link #tree(SyntaxKind, Function, Consumer)} does. Lookup scans the registry's
         * enum bindings once.
         *
         * @param <E> the root declaration enum type
         * @param <P> the grammar object type
         * @param root the declaration constant for the root node kind
         * @param grammar the grammar factory receiving each new parser
         * @param entry the rule consuming the root contents
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if the root enum is not registered or the constant is not a node kind
         */
        @NotNull
        @Contract(value = "_, _, _ -> this", mutates = "this")
        public <E extends Enum<E> & KindDeclaration, P> Builder tree(@NotNull final E root,
                @NotNull final Function<? super Parser, ? extends P> grammar,
                @NotNull final Consumer<? super P> entry) {
            Objects.requireNonNull(root, "root");
            Objects.requireNonNull(grammar, "grammar");
            Objects.requireNonNull(entry, "entry");
            final Class<E> declaration = root.getDeclaringClass();
            final EnumKinds<E> binding = this.vocabulary.registry().binding(declaration);
            if (binding == null) {
                throw new IllegalArgumentException("root's declaration enum " + declaration.getName()
                        + " is not registered in the language's kind registry");
            }
            return this.tree(binding.kind(root), grammar, entry);
        }

        /**
         * Replaces immutable lexer settings.
         *
         * @param options the settings copied with per-call cancellation
         * @return this builder
         * @throws NullPointerException if {@code options} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder lexOptions(@NotNull final LexOptions options) {
            this.lexOptions = Objects.requireNonNull(options, "options");
            return this;
        }

        /**
         * Replaces immutable parser settings.
         *
         * <p>Tree mode is selected by each facade operation; every other setting is retained.
         *
         * @param options the settings copied with per-call mode and cancellation
         * @return this builder
         * @throws NullPointerException if {@code options} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder parseOptions(@NotNull final ParseOptions options) {
            this.parseOptions = Objects.requireNonNull(options, "options");
            return this;
        }

        /**
         * Replaces the policy that divides raw trivia between adjacent significant tokens.
         *
         * @param policy the policy used by every green-tree sink
         * @return this builder
         * @throws NullPointerException if {@code policy} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder triviaPolicy(@NotNull final TriviaPolicy policy) {
            this.triviaPolicy = Objects.requireNonNull(policy, "policy");
            return this;
        }

        /**
         * Appends every constant of one language diagnostic-code enum in declaration order.
         *
         * <p>An empty enum adds nothing and does not establish {@link Language#codeSpace()}. Structural collisions are
         * validated by {@link #build()} after all declarations are known.
         *
         * @param <E> the enum type implementing {@link DiagnosticCode}
         * @param codes the enum class to register
         * @return this builder
         * @throws NullPointerException if {@code codes} is {@code null}
         * @throws IllegalArgumentException if a raw invocation supplies a non-enum class
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public <E extends Enum<E> & DiagnosticCode> Builder codes(@NotNull final Class<E> codes) {
            Objects.requireNonNull(codes, "codes");
            final E[] constants = codes.getEnumConstants();
            if (constants == null) {
                throw new IllegalArgumentException("not an enum class: " + codes.getName());
            }
            if (this.codeSpace == null && constants.length != 0) {
                this.codeSpace = constants[0].space();
            }
            for (final E code : constants) {
                this.languageCodes.add(code);
            }
            return this;
        }

        /**
         * Replaces the policy used by all facade-created diagnostic collectors.
         *
         * @param policy the immutable reporting policy
         * @return this builder
         * @throws NullPointerException if {@code policy} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder diagnosticPolicy(@NotNull final DiagnosticPolicy policy) {
            this.diagnosticPolicy = Objects.requireNonNull(policy, "policy");
            return this;
        }

        /**
         * Selects a custom renderer for explicit rendering and standard-error printing.
         *
         * <p>A custom renderer is used unchanged. A configured explain command is retained for copying but ignored.
         *
         * @param renderer the renderer used for every output destination
         * @return this builder
         * @throws NullPointerException if {@code renderer} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder renderer(@NotNull final DiagnosticRenderer renderer) {
            this.renderer = Objects.requireNonNull(renderer, "renderer");
            return this;
        }

        /**
         * Selects the command prefix included in framework-renderer explanation hints.
         *
         * <p>The setting is ignored while a custom renderer is selected, but remains part of builder copies. An empty
         * command is rejected by the framework renderer during {@link #build()}.
         *
         * @param commandPrefix a non-empty prefix, or {@code null} to disable hints
         * @return this builder
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder explainCommand(@Nullable final String commandPrefix) {
            this.explainCommand = commandPrefix;
            return this;
        }

        /**
         * Replaces the source loader used by {@link Language#parseFile(Path)}.
         *
         * @param loader the immutable loader
         * @return this builder
         * @throws NullPointerException if {@code loader} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder loader(@NotNull final SourceLoader loader) {
            this.loader = Objects.requireNonNull(loader, "loader");
            return this;
        }

        /**
         * Replaces finite limits for each fresh level-one source lineage.
         *
         * @param limits the immutable source limits
         * @return this builder
         * @throws NullPointerException if {@code limits} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder sourceLimits(@NotNull final SourceLimits limits) {
            this.sourceLimits = Objects.requireNonNull(limits, "limits");
            return this;
        }

        /**
         * Validates accumulated settings and creates an independent immutable language.
         *
         * <p>A tree language must tokenize the whole source because lossless replay cannot attach a ranged buffer.
         * Framework codes precede language constants in deterministic registration order. When no language constants
         * exist, every built language shares the same framework registry instance.
         *
         * @return a new immutable language definition
         * @throws IllegalArgumentException if a tree entry is combined with a lexer range, diagnostic ids or lint names
         *         collide, distinct code spaces share a key, a lint group is also a lint name, or an active framework
         *         explain command is empty
         */
        @NotNull
        @CheckReturnValue
        @Contract("-> new")
        public Language build() {
            if (this.tree != null && this.lexOptions.hasRange()) {
                throw new IllegalArgumentException(
                        "a language with a tree entry must not restrict the lexer range");
            }
            final CodeRegistry builtCodes;
            if (this.languageCodes.isEmpty()) {
                builtCodes = FRAMEWORK_CODES;
            } else {
                builtCodes = CodeRegistry.builder()
                        .addEnum(SourceCodes.class)
                        .addEnum(LexCodes.class)
                        .addEnum(ParseCodes.class)
                        .addEnum(SyntaxCodes.class)
                        .addEnum(TreeCodes.class)
                        .addEnum(PipelineCodes.class)
                        .addEnum(ControlCodes.class)
                        .addEnum(ReportingCodes.class)
                        .addAll(this.languageCodes)
                        .build();
            }
            final DiagnosticRenderer selectedRenderer;
            final HumanRenderer selectedConsole;
            if (this.renderer == null) {
                selectedRenderer = HumanRenderer.builder()
                        .explainCommand(this.explainCommand)
                        .build();
                selectedConsole = HumanRenderer.forTerminal()
                        .toBuilder()
                        .explainCommand(this.explainCommand)
                        .build();
            } else {
                selectedRenderer = this.renderer;
                selectedConsole = null;
            }
            return new Language(this, builtCodes, selectedRenderer, selectedConsole);
        }

        /**
         * Returns a bounded deterministic summary without callback identity.
         *
         * @return the configured language name
         */
        @NotNull
        @Override
        public String toString() {
            return "Language.Builder[name=" + this.name + "]";
        }
    }
}
