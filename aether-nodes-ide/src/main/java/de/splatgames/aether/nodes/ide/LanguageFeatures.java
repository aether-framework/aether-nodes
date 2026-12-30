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

package de.splatgames.aether.nodes.ide;

import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.ide.assist.CodeActionProvider;
import de.splatgames.aether.nodes.ide.assist.QuickFixPolicy;
import de.splatgames.aether.nodes.ide.completion.CompletionProvider;
import de.splatgames.aether.nodes.ide.diagnostics.DiagnosticsProvider;
import de.splatgames.aether.nodes.ide.format.FormattingProvider;
import de.splatgames.aether.nodes.ide.highlight.HighlightFilter;
import de.splatgames.aether.nodes.ide.highlight.HighlightKind;
import de.splatgames.aether.nodes.ide.highlight.HighlightLegend;
import de.splatgames.aether.nodes.ide.highlight.HighlightProvider;
import de.splatgames.aether.nodes.ide.highlight.TokenClassifier;
import de.splatgames.aether.nodes.ide.hints.InlayHintProvider;
import de.splatgames.aether.nodes.ide.navigation.DefinitionProvider;
import de.splatgames.aether.nodes.ide.navigation.DocumentHighlightProvider;
import de.splatgames.aether.nodes.ide.navigation.HoverProvider;
import de.splatgames.aether.nodes.ide.navigation.ReferencesProvider;
import de.splatgames.aether.nodes.ide.relex.IncrementalRelexer;
import de.splatgames.aether.nodes.ide.rename.RenameProvider;
import de.splatgames.aether.nodes.ide.signature.SignatureHelpProvider;
import de.splatgames.aether.nodes.ide.structure.DocumentLinkProvider;
import de.splatgames.aether.nodes.ide.structure.FoldingProvider;
import de.splatgames.aether.nodes.ide.structure.SymbolProvider;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.Lexer;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Registers all analysis capabilities of one language for an {@link AnalysisHost}.
 *
 * <p>Every language supplies a {@link SyntaxProvider}. Parse diagnostics are therefore always available, even
 * without an additional {@link DiagnosticsProvider}. File extensions are metadata in deterministic natural order; one
 * host serves one language and does not select a language by extension itself. A restartable lexer enables
 * {@link IdeQueries#TOKENS} and optional differential verification.
 *
 * <h2>Syntax features</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=tokenClassifierMapping :
 * final TokenClassifier classifier = TokenClassifier.builder()
 *         .map(kind(BlockKind.WORD), HighlightKind.VARIABLE)
 *         .map(kind(BlockKind.COMMENT), HighlightKind.COMMENT)
 *         .map(KindSet.of(kind(BlockKind.LBRACE), kind(BlockKind.RBRACE)), HighlightKind.OPERATOR)
 *         .build();
 * final LanguageFeatures features = LanguageFeatures.builder("blocks")
 *         .syntax(SYNTAX)
 *         .highlighting(classifier)
 *         .build();
 * try (AnalysisHost host = AnalysisHost.builder(features).build()) {
 *     final Analysis analysis = open(host, "mem:///highlight.blocks", TEXT);
 *     final FileId file = analysis.fileId(VfsPath.of("mem:///highlight.blocks"));
 *     return analysis.highlights(file, null, Cancellation.NONE).stream()
 *             .map(token -> token.kind().name() + "@" + token.start() + ".." + token.end())
 *             .toList();
 * }
 * }
 * <!-- @formatter:on -->
 * A {@link HighlightFilter} next to the classifier keeps parts of a file free of these colours.
 *
 * <h2>Navigation and formatting</h2>
 * {@link de.splatgames.aether.nodes.ide.navigation.HoverProvider},
 * {@link de.splatgames.aether.nodes.ide.navigation.DefinitionProvider} and
 * {@link de.splatgames.aether.nodes.ide.navigation.ReferencesProvider} provide request-time navigation.
 * {@link de.splatgames.aether.nodes.ide.navigation.DocumentHighlightProvider} marks the occurrences of the symbol under
 * the caret; a language with references but without that provider derives highlights from its references. A
 * {@link de.splatgames.aether.nodes.ide.format.FormattingProvider} supplies complete formatted text for minimal
 * whole-file and range replacements. Their type pages contain compiled registration examples.
 *
 * <h2>Help while typing</h2>
 * A {@link de.splatgames.aether.nodes.ide.completion.CompletionProvider} offers what can be written at the caret. Next
 * to the provider a language names the characters after which a client asks without being told to, such as a dot. Its
 * type page contains compiled examples for the list and for details that are loaded when the user selects an item. A
 * {@link de.splatgames.aether.nodes.ide.signature.SignatureHelpProvider} shows the signature of a call while its
 * arguments are written.
 *
 * <h2>Quick fixes and code actions</h2>
 * The fixes that diagnostics carry are offered without any registration. A
 * {@link de.splatgames.aether.nodes.ide.assist.QuickFixPolicy} changes how they are offered, and a
 * {@link de.splatgames.aether.nodes.ide.assist.CodeActionProvider} adds actions of the language.
 *
 * <h2>Rename</h2>
 * A {@link RenameProvider} changes a name in every file that uses it, or refuses with a reason. Its type page contains
 * a complete compiled example.
 *
 * <h2>Inlay hints</h2>
 * An {@link InlayHintProvider} shows small texts between the characters, such as an inferred type or the name of a
 * parameter. Its type page contains a complete compiled example.
 *
 * <h2>Diagnostics</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=languageFeaturesDiagnostics :
 * final DiagnosticsProvider provider = (context, diagnostics) -> diagnostics.emit(
 *         Diagnostic.warning(context.unit().span(0, 1), "first token"));
 * final LanguageFeatures features = LanguageFeatures.builder("tiny")
 *         .syntax(SYNTAX)
 *         .diagnostics(provider)
 *         .build();
 * try (AnalysisHost host = AnalysisHost.builder(features).build()) {
 *     final VfsPath path = VfsPath.of("mem:///diagnostics.tiny");
 *     host.apply(WorkspaceChange.builder().setOverlay(path, "a", List.of()).build());
 *     final Analysis analysis = host.snapshot();
 *     final FileId file = analysis.fileId(path);
 *     return features.supports(LanguageFeatures.Feature.DIAGNOSTICS)
 *             && analysis.diagnostics(file, Cancellation.NONE).stream().anyMatch(item ->
 *             item.range().equals(TextRange.of(0, 1))
 *                     && item.diagnostic().message().toPlainString().equals("first token"));
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Incremental tokens</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=languageFeaturesRelex :
 * final LanguageFeatures features = LanguageFeatures.builder("tiny")
 *         .syntax(SYNTAX)
 *         .restartableLexer(LEXER, VOCABULARY,
 *                 LexOptions.defaults()
 *                         .withStates(ModeTable.create(LexOptions.defaults().initialModes()))
 *                         .withLookahead(true))
 *         .build();
 * try (AnalysisHost host = AnalysisHost.builder(features).build()) {
 *     final VfsPath path = VfsPath.of("mem:///tokens.tiny");
 *     host.apply(WorkspaceChange.builder().setOverlay(path, "a + b", List.of()).build());
 *     final Analysis analysis = host.snapshot();
 *     final FileId file = analysis.fileId(path);
 *     return analysis.query(IdeQueries.TOKENS, file, Cancellation.NONE).size();
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe when registered providers honor their thread-safety contracts. Builders are
 * mutable and confined to one thread; each build snapshots their state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AnalysisHost#builder(LanguageFeatures)
 */
public final class LanguageFeatures {

    /**
     * Maximum language-id length in diagnostic summaries, including the truncation marker.
     */
    private static final int MAX_RENDERED_LANGUAGE_ID_LENGTH = 64;

    /**
     * Maximum extension length in diagnostic summaries, including the truncation marker.
     */
    private static final int MAX_RENDERED_EXTENSION_LENGTH = 32;

    /**
     * Maximum number of extensions included in diagnostic summaries.
     */
    private static final int MAX_RENDERED_EXTENSIONS = 4;

    /**
     * Stable language identifier.
     */
    @NotNull
    private final String languageId;

    /**
     * File extensions in deterministic natural order.
     */
    @NotNull
    private final Set<String> fileExtensions;

    /**
     * Required syntax provider.
     */
    @NotNull
    private final SyntaxProvider syntaxProvider;

    /**
     * Optional additional diagnostics provider.
     */
    @Nullable
    private final DiagnosticsProvider diagnosticsProvider;

    /**
     * Optional exact-kind syntactic classifier.
     */
    @Nullable
    private final TokenClassifier tokenClassifier;

    /**
     * Optional filter of syntactic colours, only present with a classifier.
     *
     * @since 0.2.0
     */
    @Nullable
    private final HighlightFilter highlightFilter;

    /**
     * Optional semantic highlighting provider.
     */
    @Nullable
    private final HighlightProvider highlightProvider;

    /**
     * Standard and registered custom highlight kinds.
     */
    @NotNull
    private final HighlightLegend highlightLegend;

    /**
     * Optional folding provider.
     */
    @Nullable
    private final FoldingProvider foldingProvider;

    /**
     * Optional inlay-hint provider.
     *
     * @since 0.2.0
     */
    @Nullable
    private final InlayHintProvider inlayHintProvider;

    /**
     * Optional document-symbol provider.
     */
    @Nullable
    private final SymbolProvider symbolProvider;

    /**
     * Optional document-link provider.
     */
    @Nullable
    private final DocumentLinkProvider linkProvider;

    /**
     * Optional hover provider.
     */
    @Nullable
    private final HoverProvider hoverProvider;

    /**
     * Optional definition-navigation provider.
     */
    @Nullable
    private final DefinitionProvider definitionProvider;

    /**
     * Optional reference-discovery provider.
     */
    @Nullable
    private final ReferencesProvider referencesProvider;

    /**
     * Optional document-highlight provider that replaces the derivation from references.
     */
    @Nullable
    private final DocumentHighlightProvider documentHighlightProvider;

    /**
     * Optional completion provider.
     *
     * @since 0.2.0
     */
    @Nullable
    private final CompletionProvider completionProvider;

    /**
     * Characters after which a client asks for completion, in natural order.
     *
     * @since 0.2.0
     */
    @NotNull
    private final Set<Character> completionTriggers;

    /**
     * Optional signature help provider.
     *
     * @since 0.2.0
     */
    @Nullable
    private final SignatureHelpProvider signatureHelpProvider;

    /**
     * Characters after which a client asks for signature help, in natural order.
     *
     * @since 0.2.0
     */
    @NotNull
    private final Set<Character> signatureHelpTriggers;

    /**
     * Characters after which a client that shows signature help asks again, in natural order.
     *
     * @since 0.2.0
     */
    @NotNull
    private final Set<Character> signatureHelpRetriggers;

    /**
     * Optional formatting provider.
     */
    @Nullable
    private final FormattingProvider formattingProvider;

    /**
     * Optional provider of the language's own code actions.
     *
     * @since 0.2.0
     */
    @Nullable
    private final CodeActionProvider codeActionProvider;

    /**
     * Kinds of code action the language can offer, in natural order.
     *
     * @since 0.2.0
     */
    @NotNull
    private final Set<CodeActionKind> codeActionKinds;

    /**
     * Optional policy for the fixes of diagnostics.
     *
     * @since 0.2.0
     */
    @Nullable
    private final QuickFixPolicy quickFixPolicy;

    /**
     * Optional rename provider.
     *
     * @since 0.2.0
     */
    @Nullable
    private final RenameProvider renameProvider;

    /**
     * Optional incremental lexer.
     */
    @Nullable
    private final IncrementalRelexer relexer;

    /**
     * Captures one immutable snapshot of a builder.
     *
     * <p>The builder is read directly instead of through a parameter for each value, so that a new capability needs a
     * field, an accessor and a builder method, and nothing in a list that every capability shares.
     *
     * @param builder the builder whose current state is copied
     * @throws IllegalStateException if no syntax provider was configured
     */
    private LanguageFeatures(@NotNull final Builder builder) {
        if (builder.syntaxProvider == null) {
            throw new IllegalStateException("a syntax provider is required: call syntax(...)");
        }
        this.languageId = builder.languageId;
        this.fileExtensions = Collections.unmodifiableSortedSet(new TreeSet<>(builder.fileExtensions));
        this.syntaxProvider = builder.syntaxProvider;
        this.diagnosticsProvider = builder.diagnosticsProvider;
        this.tokenClassifier = builder.tokenClassifier;
        this.highlightFilter = builder.highlightFilter;
        this.highlightProvider = builder.highlightProvider;
        this.highlightLegend = builder.highlightLegend;
        this.foldingProvider = builder.foldingProvider;
        this.inlayHintProvider = builder.inlayHintProvider;
        this.symbolProvider = builder.symbolProvider;
        this.linkProvider = builder.linkProvider;
        this.hoverProvider = builder.hoverProvider;
        this.definitionProvider = builder.definitionProvider;
        this.referencesProvider = builder.referencesProvider;
        this.documentHighlightProvider = builder.documentHighlightProvider;
        this.completionProvider = builder.completionProvider;
        this.completionTriggers = builder.completionTriggers;
        this.signatureHelpProvider = builder.signatureHelpProvider;
        this.signatureHelpTriggers = builder.signatureHelpTriggers;
        this.signatureHelpRetriggers = builder.signatureHelpRetriggers;
        this.formattingProvider = builder.formattingProvider;
        this.codeActionProvider = builder.codeActionProvider;
        this.codeActionKinds = builder.offeredActionKinds();
        this.quickFixPolicy = builder.quickFixPolicy;
        this.renameProvider = builder.renameProvider;
        this.relexer = builder.relexer;
    }

    /**
     * Starts a language capability builder.
     *
     * @param languageId the stable non-blank language identifier
     * @return a new builder with no extensions, lexer or diagnostics provider
     * @throws NullPointerException if {@code languageId} is {@code null}
     * @throws IllegalArgumentException if {@code languageId} is blank
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static Builder builder(@NotNull final String languageId) {
        Objects.requireNonNull(languageId, "languageId");
        if (languageId.isBlank()) {
            throw new IllegalArgumentException("languageId must not be blank");
        }
        return new Builder(languageId);
    }

    /**
     * Returns the stable language identifier.
     *
     * @return the exact identifier supplied to {@link #builder(String)}
     */
    @NotNull
    @Contract(pure = true)
    public String languageId() {
        return this.languageId;
    }

    /**
     * Returns recognized file extensions without leading dots.
     *
     * @return an unmodifiable set in natural string order
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public Set<String> fileExtensions() {
        return this.fileExtensions;
    }

    /**
     * Reports whether the language supplies a feature through this host version.
     *
     * <p>Diagnostics and tree-derived selection ranges are always available. Highlighting requires either a syntactic
     * classifier or semantic provider. Folding, symbols, links, hover, definitions, references, completion, signature
     * help, rename and inlay hints require their corresponding provider. Document highlights require a
     * document-highlight provider or a references provider, from which they are derived. Whole-document and range
     * formatting both require a formatting provider. Code actions are always available, because the fixes of
     * diagnostics need no provider. More enum constants may be added; source-compatible switches require a
     * {@code default} branch.
     *
     * @param feature the feature to inspect
     * @return whether the corresponding analysis operation is available
     * @throws NullPointerException if {@code feature} is {@code null}
     */
    @Contract(pure = true)
    public boolean supports(@NotNull final Feature feature) {
        return switch (Objects.requireNonNull(feature, "feature")) {
            case DIAGNOSTICS, SELECTION_RANGES, CODE_ACTIONS -> true;
            case HIGHLIGHTING -> this.tokenClassifier != null || this.highlightProvider != null;
            case FOLDING -> this.foldingProvider != null;
            case INLAY_HINTS -> this.inlayHintProvider != null;
            case SYMBOLS -> this.symbolProvider != null;
            case LINKS -> this.linkProvider != null;
            case HOVER -> this.hoverProvider != null;
            case DEFINITION -> this.definitionProvider != null;
            case REFERENCES -> this.referencesProvider != null;
            case DOCUMENT_HIGHLIGHTS -> this.documentHighlightProvider != null || this.referencesProvider != null;
            case FORMATTING, RANGE_FORMATTING -> this.formattingProvider != null;
            case COMPLETION -> this.completionProvider != null;
            case SIGNATURE_HELP -> this.signatureHelpProvider != null;
            case RENAME -> this.renameProvider != null;
        };
    }

    /**
     * Returns the provider used by the analysis host to parse files.
     *
     * <p>Language code normally registers this value and lets the host invoke it rather than calling it directly.
     *
     * @return the exact required syntax provider
     */
    @NotNull
    @Contract(pure = true)
    public SyntaxProvider syntaxProvider() {
        return this.syntaxProvider;
    }

    /**
     * Returns the provider used by the host for additional language diagnostics.
     *
     * @return the configured provider, or {@code null} when only parse diagnostics are available
     */
    @Nullable
    @Contract(pure = true)
    public DiagnosticsProvider diagnosticsProvider() {
        return this.diagnosticsProvider;
    }

    /**
     * Returns the complete highlight legend used by request results.
     *
     * @return the standard legend or the legend built from registered custom kinds
     */
    @NotNull
    @Contract(pure = true)
    public HighlightLegend highlightLegend() {
        return this.highlightLegend;
    }

    /**
     * Returns the classifier called by the host for syntax tokens and trivia.
     *
     * @return the configured classifier, or {@code null} when syntactic highlighting is disabled
     */
    @Nullable
    @Contract(pure = true)
    public TokenClassifier tokenClassifier() {
        return this.tokenClassifier;
    }

    /**
     * Returns the filter that keeps parts of a file free of the classifier's colours.
     *
     * @return the filter registered together with {@link #tokenClassifier()}, or {@code null} when every classified
     *         token keeps its colour
     * @since 0.2.0
     */
    @Nullable
    @Contract(pure = true)
    public HighlightFilter highlightFilter() {
        return this.highlightFilter;
    }

    /**
     * Returns the provider called by the host for semantic highlight tokens.
     *
     * @return the configured provider, or {@code null} when semantic highlighting is disabled
     */
    @Nullable
    @Contract(pure = true)
    public HighlightProvider highlightProvider() {
        return this.highlightProvider;
    }

    /**
     * Returns the provider called by the host for folding ranges.
     *
     * @return the configured provider, or {@code null} when folding is disabled
     */
    @Nullable
    @Contract(pure = true)
    public FoldingProvider foldingProvider() {
        return this.foldingProvider;
    }

    /**
     * Returns the provider called by the host for inlay hints and their tooltips.
     *
     * @return the configured provider, or {@code null} when inlay hints are disabled
     * @since 0.2.0
     */
    @Nullable
    @Contract(pure = true)
    public InlayHintProvider inlayHintProvider() {
        return this.inlayHintProvider;
    }

    /**
     * Returns the provider called by the host for document symbols.
     *
     * @return the configured provider, or {@code null} when symbols are disabled
     */
    @Nullable
    @Contract(pure = true)
    public SymbolProvider symbolProvider() {
        return this.symbolProvider;
    }

    /**
     * Returns the provider called by the host for document links.
     *
     * @return the configured provider, or {@code null} when links are disabled
     */
    @Nullable
    @Contract(pure = true)
    public DocumentLinkProvider linkProvider() {
        return this.linkProvider;
    }

    /**
     * Returns the provider called by the host for hover information.
     *
     * @return the configured provider, or {@code null} when hover is disabled
     */
    @Nullable
    @Contract(pure = true)
    public HoverProvider hoverProvider() {
        return this.hoverProvider;
    }

    /**
     * Returns the provider called by the host for definition targets.
     *
     * @return the configured provider, or {@code null} when definition navigation is disabled
     */
    @Nullable
    @Contract(pure = true)
    public DefinitionProvider definitionProvider() {
        return this.definitionProvider;
    }

    /**
     * Returns the provider called by the host for reference locations.
     *
     * @return the configured provider, or {@code null} when reference discovery is disabled
     */
    @Nullable
    @Contract(pure = true)
    public ReferencesProvider referencesProvider() {
        return this.referencesProvider;
    }

    /**
     * Returns the provider registered by the language for document highlights.
     *
     * <p>The value is the explicitly registered provider only. When it is {@code null} and a
     * {@link #referencesProvider()} is present, the host still answers highlight requests by deriving them from
     * references; {@link #supports(Feature)} reports {@link Feature#DOCUMENT_HIGHLIGHTS} in both cases.
     *
     * @return the registered provider, or {@code null} when highlights are derived from references or unavailable
     */
    @Nullable
    @Contract(pure = true)
    public DocumentHighlightProvider documentHighlightProvider() {
        return this.documentHighlightProvider;
    }

    /**
     * Returns the provider called by the host for completion.
     *
     * @return the configured provider, or {@code null} when completion is disabled
     * @since 0.2.0
     */
    @Nullable
    @Contract(pure = true)
    public CompletionProvider completionProvider() {
        return this.completionProvider;
    }

    /**
     * Returns the characters after which a client asks for completion without being told to.
     *
     * @return an unmodifiable set in ascending order; empty without a provider or without trigger characters
     * @since 0.2.0
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public Set<Character> completionTriggers() {
        return this.completionTriggers;
    }

    /**
     * Returns the provider called by the host for signature help.
     *
     * @return the configured provider, or {@code null} when signature help is disabled
     * @since 0.2.0
     */
    @Nullable
    @Contract(pure = true)
    public SignatureHelpProvider signatureHelpProvider() {
        return this.signatureHelpProvider;
    }

    /**
     * Returns the characters after which a client asks for signature help without being told to.
     *
     * @return an unmodifiable set in ascending order; empty without a provider or without trigger characters
     * @since 0.2.0
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public Set<Character> signatureHelpTriggers() {
        return this.signatureHelpTriggers;
    }

    /**
     * Returns the characters after which a client asks again while it shows signature help.
     *
     * @return an unmodifiable set in ascending order; empty without a provider or without such characters
     * @since 0.2.0
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public Set<Character> signatureHelpRetriggers() {
        return this.signatureHelpRetriggers;
    }

    /**
     * Returns the provider called by the host for whole-file and range formatting.
     *
     * @return the configured provider, or {@code null} when formatting is disabled
     */
    @Nullable
    @Contract(pure = true)
    public FormattingProvider formattingProvider() {
        return this.formattingProvider;
    }

    /**
     * Returns the provider called by the host for the language's own code actions.
     *
     * @return the configured provider, or {@code null} when only the fixes of diagnostics are offered
     * @since 0.2.0
     */
    @Nullable
    @Contract(pure = true)
    public CodeActionProvider codeActionProvider() {
        return this.codeActionProvider;
    }

    /**
     * Returns the kinds of code action that the language can offer, for a server to announce.
     *
     * @return an unmodifiable set in natural order: always {@link CodeActionKind#QUICK_FIX}, with a policy also
     *         {@link CodeActionKind#SOURCE_FIX_ALL}, and the kinds registered with the provider
     * @since 0.2.0
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public Set<CodeActionKind> codeActionKinds() {
        return this.codeActionKinds;
    }

    /**
     * Returns the policy that decides how the fixes of diagnostics are offered.
     *
     * @return the configured policy, or {@code null} when every fix is offered with its default presentation
     * @since 0.2.0
     */
    @Nullable
    @Contract(pure = true)
    public QuickFixPolicy quickFixPolicy() {
        return this.quickFixPolicy;
    }

    /**
     * Returns the provider called by the host for renames and the check before them.
     *
     * @return the configured provider, or {@code null} when rename is disabled
     * @since 0.2.0
     */
    @Nullable
    @Contract(pure = true)
    public RenameProvider renameProvider() {
        return this.renameProvider;
    }

    /**
     * Returns the incremental lexer used by {@link IdeQueries#TOKENS}.
     *
     * @return the configured relexer, or {@code null} when token queries are unavailable
     */
    @Nullable
    @Contract(pure = true)
    public IncrementalRelexer relexer() {
        return this.relexer;
    }

    /**
     * Returns a bounded capability description.
     *
     * @return the abbreviated language id and at most four abbreviated extensions
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        final StringBuilder result = new StringBuilder("LanguageFeatures[");
        result.append(this.renderedLanguageId()).append(", extensions=[");
        int rendered = 0;
        for (final String extension : this.fileExtensions) {
            if (rendered == MAX_RENDERED_EXTENSIONS) {
                result.append(", ... +").append(this.fileExtensions.size() - rendered).append(" more");
                break;
            }
            if (rendered > 0) {
                result.append(", ");
            }
            result.append(boundedOneLine(extension, MAX_RENDERED_EXTENSION_LENGTH));
            rendered++;
        }
        return result.append("]]").toString();
    }

    /**
     * Returns the bounded language id used in host-state summaries.
     *
     * @return a one-line language id of at most 64 UTF-16 units
     */
    @NotNull
    @Contract(pure = true)
    String renderedLanguageId() {
        return boundedOneLine(this.languageId, MAX_RENDERED_LANGUAGE_ID_LENGTH);
    }

    /**
     * Renders one bounded single-line summary value without splitting a surrogate pair.
     *
     * @param value the value to render
     * @param maximumLength maximum output length, including a possible three-character truncation marker
     * @return a one-line value no longer than {@code maximumLength}
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    private static String boundedOneLine(@NotNull final String value, final int maximumLength) {
        Objects.requireNonNull(value, "value");
        final boolean truncated = value.length() > maximumLength;
        int prefixLength = truncated ? maximumLength - 3 : value.length();
        if (prefixLength > 0 && prefixLength < value.length()
                && Character.isHighSurrogate(value.charAt(prefixLength - 1))
                && Character.isLowSurrogate(value.charAt(prefixLength))) {
            prefixLength--;
        }
        final StringBuilder result = new StringBuilder(maximumLength);
        for (int index = 0; index < prefixLength; index++) {
            final char character = value.charAt(index);
            if (character == '\r') {
                result.append(' ');
                if (index + 1 < prefixLength && value.charAt(index + 1) == '\n') {
                    index++;
                }
            } else if (character == '\n') {
                result.append(' ');
            } else {
                result.append(character);
            }
        }
        if (truncated) {
            result.append("...");
        }
        return result.toString();
    }

    /**
     * Names protocol-independent language features that a host can advertise.
     *
     * <p>The enum is open to additional constants in later releases. Switches that must stay source-compatible
     * require a {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Feature {
        /**
         * Syntax and language diagnostics.
         */
        DIAGNOSTICS,
        /**
         * Token- or syntax-based highlighting.
         */
        HIGHLIGHTING,
        /**
         * Foldable source regions.
         */
        FOLDING,
        /**
         * Hierarchical document symbols.
         */
        SYMBOLS,
        /**
         * Nested selection ranges.
         */
        SELECTION_RANGES,
        /**
         * Links embedded in source text.
         */
        LINKS,
        /**
         * Hover information.
         */
        HOVER,
        /**
         * Definition navigation.
         */
        DEFINITION,
        /**
         * Reference discovery.
         */
        REFERENCES,
        /**
         * Occurrences of the symbol under the caret in one document, registered or derived from references.
         */
        DOCUMENT_HIGHLIGHTS,
        /**
         * Whole-document formatting.
         */
        FORMATTING,
        /**
         * Range-limited formatting.
         */
        RANGE_FORMATTING,
        /**
         * Proposals for what can be written at the caret.
         *
         * @since 0.2.0
         */
        COMPLETION,
        /**
         * Signatures of the call around the caret.
         *
         * @since 0.2.0
         */
        SIGNATURE_HELP,
        /**
         * Fixes of diagnostics and further changes offered at a place.
         *
         * @since 0.2.0
         */
        CODE_ACTIONS,
        /**
         * One new name for everything that a name stands for.
         *
         * @since 0.2.0
         */
        RENAME,
        /**
         * Small texts between the characters of the source.
         *
         * @since 0.2.0
         */
        INLAY_HINTS
    }

    /**
     * Builds immutable language capabilities.
     *
     * <p>Repeated configuration calls replace the corresponding prior value. The builder stays usable after a build.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * Stable language id validated by the factory.
         */
        @NotNull
        private final String languageId;

        /**
         * Mutable replacement set of file extensions.
         */
        @NotNull
        private Set<String> fileExtensions = Set.of();

        /**
         * Required syntax provider, installed before build.
         */
        @Nullable
        private SyntaxProvider syntaxProvider;

        /**
         * Optional language diagnostics provider.
         */
        @Nullable
        private DiagnosticsProvider diagnosticsProvider;

        /**
         * Optional syntactic token classifier.
         */
        @Nullable
        private TokenClassifier tokenClassifier;

        /**
         * Optional filter that belongs to the current classifier.
         *
         * @since 0.2.0
         */
        @Nullable
        private HighlightFilter highlightFilter;

        /**
         * Optional semantic highlighting provider.
         */
        @Nullable
        private HighlightProvider highlightProvider;

        /**
         * Eagerly validated standard and custom highlight legend.
         */
        @NotNull
        private HighlightLegend highlightLegend = HighlightLegend.standard();

        /**
         * Optional folding provider.
         */
        @Nullable
        private FoldingProvider foldingProvider;

        /**
         * Optional inlay-hint provider.
         *
         * @since 0.2.0
         */
        @Nullable
        private InlayHintProvider inlayHintProvider;

        /**
         * Optional document-symbol provider.
         */
        @Nullable
        private SymbolProvider symbolProvider;

        /**
         * Optional document-link provider.
         */
        @Nullable
        private DocumentLinkProvider linkProvider;

        /**
         * Optional hover provider.
         */
        @Nullable
        private HoverProvider hoverProvider;

        /**
         * Optional definition-navigation provider.
         */
        @Nullable
        private DefinitionProvider definitionProvider;

        /**
         * Optional reference-discovery provider.
         */
        @Nullable
        private ReferencesProvider referencesProvider;

        /**
         * Optional document-highlight provider.
         */
        @Nullable
        private DocumentHighlightProvider documentHighlightProvider;

        /**
         * Optional completion provider.
         *
         * @since 0.2.0
         */
        @Nullable
        private CompletionProvider completionProvider;

        /**
         * Immutable completion trigger characters in natural order.
         *
         * @since 0.2.0
         */
        @NotNull
        private Set<Character> completionTriggers = Set.of();

        /**
         * Optional signature help provider.
         *
         * @since 0.2.0
         */
        @Nullable
        private SignatureHelpProvider signatureHelpProvider;

        /**
         * Immutable signature help trigger characters in natural order.
         *
         * @since 0.2.0
         */
        @NotNull
        private Set<Character> signatureHelpTriggers = Set.of();

        /**
         * Immutable signature help retrigger characters in natural order.
         *
         * @since 0.2.0
         */
        @NotNull
        private Set<Character> signatureHelpRetriggers = Set.of();

        /**
         * Optional formatting provider.
         */
        @Nullable
        private FormattingProvider formattingProvider;

        /**
         * Optional code action provider.
         *
         * @since 0.2.0
         */
        @Nullable
        private CodeActionProvider codeActionProvider;

        /**
         * Kinds registered with the code action provider.
         *
         * @since 0.2.0
         */
        @NotNull
        private Set<CodeActionKind> providedActionKinds = Set.of();

        /**
         * Optional policy for the fixes of diagnostics.
         *
         * @since 0.2.0
         */
        @Nullable
        private QuickFixPolicy quickFixPolicy;

        /**
         * Optional rename provider.
         *
         * @since 0.2.0
         */
        @Nullable
        private RenameProvider renameProvider;

        /**
         * Optional validated incremental relexer.
         */
        @Nullable
        private IncrementalRelexer relexer;

        /**
         * Creates an empty builder for one validated language id.
         *
         * @param languageId the validated language id
         */
        private Builder(@NotNull final String languageId) {
            this.languageId = languageId;
        }

        /**
         * Replaces the recognized extension set.
         *
         * @param extensions extensions without a leading dot or slash
         * @return this builder
         * @throws NullPointerException if {@code extensions} or an element is {@code null}
         * @throws IllegalArgumentException if an extension is empty, starts with a dot or contains a slash
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder fileExtensions(@NotNull final String... extensions) {
            Objects.requireNonNull(extensions, "extensions");
            final TreeSet<String> copy = new TreeSet<>();
            for (int index = 0; index < extensions.length; index++) {
                final String extension = Objects.requireNonNull(extensions[index], "extensions[" + index + "]");
                if (extension.isEmpty() || extension.startsWith(".") || extension.indexOf('/') >= 0) {
                    throw new IllegalArgumentException("invalid file extension: " + extension);
                }
                copy.add(extension);
            }
            this.fileExtensions = Collections.unmodifiableSortedSet(copy);
            return this;
        }

        /**
         * Replaces the required syntax provider.
         *
         * @param provider the thread-safe syntax provider
         * @return this builder
         * @throws NullPointerException if {@code provider} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder syntax(@NotNull final SyntaxProvider provider) {
            this.syntaxProvider = Objects.requireNonNull(provider, "provider");
            return this;
        }

        /**
         * Builds and replaces the incremental relexer.
         *
         * @param lexer the stateless restartable lexer
         * @param vocabulary the token vocabulary
         * @param options complete-unit options recording states and lookahead
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if options do not record states and lookahead or configure a sub-range
         */
        @NotNull
        @Contract(value = "_, _, _ -> this", mutates = "this")
        public Builder restartableLexer(@NotNull final Lexer lexer, @NotNull final Vocabulary vocabulary,
                                        @NotNull final LexOptions options) {
            this.relexer = IncrementalRelexer.of(lexer, vocabulary, options);
            return this;
        }

        /**
         * Replaces the optional language diagnostics provider.
         *
         * @param provider the thread-safe diagnostics provider
         * @return this builder
         * @throws NullPointerException if {@code provider} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder diagnostics(@NotNull final DiagnosticsProvider provider) {
            this.diagnosticsProvider = Objects.requireNonNull(provider, "provider");
            return this;
        }

        /**
         * Replaces the syntactic token classifier and removes a highlight filter set before.
         *
         * @param classifier the pure thread-safe token and trivia classifier
         * @return this builder
         * @throws NullPointerException if {@code classifier} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder highlighting(@NotNull final TokenClassifier classifier) {
            this.tokenClassifier = Objects.requireNonNull(classifier, "classifier");
            this.highlightFilter = null;
            return this;
        }

        /**
         * Replaces the syntactic token classifier together with the filter of its colours.
         *
         * <p>The filter names parts of a file whose tokens and comments get no colour from the classifier. The last
         * highlighting call decides both values; {@link #highlighting(TokenClassifier)} removes the filter.
         *
         * @param classifier the pure thread-safe token and trivia classifier
         * @param filter the thread-safe filter
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}; the builder is unchanged then
         * @since 0.2.0
         */
        @NotNull
        @Contract(value = "_, _ -> this", mutates = "this")
        public Builder highlighting(@NotNull final TokenClassifier classifier, @NotNull final HighlightFilter filter) {
            Objects.requireNonNull(classifier, "classifier");
            Objects.requireNonNull(filter, "filter");
            this.tokenClassifier = classifier;
            this.highlightFilter = filter;
            return this;
        }

        /**
         * Replaces the semantic highlighting provider.
         *
         * @param provider the thread-safe semantic provider
         * @return this builder
         * @throws NullPointerException if {@code provider} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder semanticHighlighting(@NotNull final HighlightProvider provider) {
            this.highlightProvider = Objects.requireNonNull(provider, "provider");
            return this;
        }

        /**
         * Replaces and eagerly validates the custom highlight-kind sequence.
         *
         * @param kinds custom kinds in super-type-before-subtype order
         * @return this builder
         * @throws NullPointerException if the list or an element is {@code null}
         * @throws IllegalArgumentException if a kind is standard, duplicated, out of super-type order or over the limit
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder customHighlightKinds(@NotNull final List<HighlightKind> kinds) {
            this.highlightLegend = HighlightLegend.of(kinds);
            return this;
        }

        /**
         * Replaces the folding provider.
         *
         * @param provider the thread-safe folding provider
         * @return this builder
         * @throws NullPointerException if {@code provider} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder folding(@NotNull final FoldingProvider provider) {
            this.foldingProvider = Objects.requireNonNull(provider, "provider");
            return this;
        }

        /**
         * Replaces the inlay-hint provider.
         *
         * @param provider the thread-safe inlay-hint provider
         * @return this builder
         * @throws NullPointerException if {@code provider} is {@code null}
         * @since 0.2.0
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder inlayHints(@NotNull final InlayHintProvider provider) {
            this.inlayHintProvider = Objects.requireNonNull(provider, "provider");
            return this;
        }

        /**
         * Replaces the document-symbol provider.
         *
         * @param provider the thread-safe symbol provider
         * @return this builder
         * @throws NullPointerException if {@code provider} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder symbols(@NotNull final SymbolProvider provider) {
            this.symbolProvider = Objects.requireNonNull(provider, "provider");
            return this;
        }

        /**
         * Replaces the document-link provider.
         *
         * @param provider the thread-safe link provider
         * @return this builder
         * @throws NullPointerException if {@code provider} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder links(@NotNull final DocumentLinkProvider provider) {
            this.linkProvider = Objects.requireNonNull(provider, "provider");
            return this;
        }

        /**
         * Replaces the hover provider.
         *
         * @param provider the thread-safe hover provider
         * @return this builder
         * @throws NullPointerException if {@code provider} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder hover(@NotNull final HoverProvider provider) {
            this.hoverProvider = Objects.requireNonNull(provider, "provider");
            return this;
        }

        /**
         * Replaces the definition-navigation provider.
         *
         * @param provider the thread-safe definition provider
         * @return this builder
         * @throws NullPointerException if {@code provider} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder definition(@NotNull final DefinitionProvider provider) {
            this.definitionProvider = Objects.requireNonNull(provider, "provider");
            return this;
        }

        /**
         * Replaces the reference-discovery provider.
         *
         * @param provider the thread-safe references provider
         * @return this builder
         * @throws NullPointerException if {@code provider} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder references(@NotNull final ReferencesProvider provider) {
            this.referencesProvider = Objects.requireNonNull(provider, "provider");
            return this;
        }

        /**
         * Replaces the document-highlight provider.
         *
         * <p>Registration is optional for a language with a references provider: without it, highlights are the
         * references in the requested document, declaration included, each of kind
         * {@link de.splatgames.aether.nodes.ide.navigation.DocumentHighlightKind#TEXT}. A registered provider
         * replaces that derivation. The derivation runs the references provider in full, for the whole workspace, and
         * drops the results in other files afterwards, so a language whose references are expensive should register its
         * own provider.
         *
         * @param provider the thread-safe document-highlight provider
         * @return this builder
         * @throws NullPointerException if {@code provider} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder documentHighlights(@NotNull final DocumentHighlightProvider provider) {
            this.documentHighlightProvider = Objects.requireNonNull(provider, "provider");
            return this;
        }

        /**
         * Replaces the completion provider, without trigger characters.
         *
         * <p>A client then asks when the user types a word or requests completion explicitly.
         *
         * @param provider the thread-safe completion provider
         * @return this builder
         * @throws NullPointerException if {@code provider} is {@code null}
         * @since 0.2.0
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder completion(@NotNull final CompletionProvider provider) {
            return this.completion(provider, Set.of());
        }

        /**
         * Replaces the completion provider and its trigger characters.
         *
         * <p>Trigger characters are the ones after which something new can be written, such as a dot or an opening
         * bracket. Letters and digits do not belong here: clients ask for completion anyway while a word is typed. The
         * set may be empty.
         *
         * @param provider the thread-safe completion provider
         * @param triggers the characters after which a client asks without being told to; copied
         * @return this builder
         * @throws NullPointerException if an argument or a character is {@code null}
         * @throws IllegalArgumentException if a character is half of a surrogate pair
         * @since 0.2.0
         */
        @NotNull
        @Contract(value = "_, _ -> this", mutates = "this")
        public Builder completion(@NotNull final CompletionProvider provider,
                                  @NotNull final Set<Character> triggers) {
            Objects.requireNonNull(provider, "provider");
            this.completionTriggers = triggerCharacters(triggers, "triggers");
            this.completionProvider = provider;
            return this;
        }

        /**
         * Replaces the signature help provider and its trigger characters, without further retrigger characters.
         *
         * @param provider the thread-safe signature help provider
         * @param triggers the characters after which a client asks without being told to, such as an opening bracket
         *                 and a comma; copied
         * @return this builder
         * @throws NullPointerException if an argument or a character is {@code null}
         * @throws IllegalArgumentException if a character is half of a surrogate pair
         * @since 0.2.0
         */
        @NotNull
        @Contract(value = "_, _ -> this", mutates = "this")
        public Builder signatureHelp(@NotNull final SignatureHelpProvider provider,
                                     @NotNull final Set<Character> triggers) {
            return this.signatureHelp(provider, triggers, Set.of());
        }

        /**
         * Replaces the signature help provider with its trigger and retrigger characters.
         *
         * <p>While help is shown, a client asks again after the trigger characters as well. The retrigger characters
         * are those that must not open the help but may change it, such as a closing bracket. Both sets may be empty.
         *
         * @param provider the thread-safe signature help provider
         * @param triggers the characters after which a client asks without being told to; copied
         * @param retriggers the characters after which a client asks again while help is shown; copied
         * @return this builder
         * @throws NullPointerException if an argument or a character is {@code null}
         * @throws IllegalArgumentException if a character is half of a surrogate pair
         * @since 0.2.0
         */
        @NotNull
        @Contract(value = "_, _, _ -> this", mutates = "this")
        public Builder signatureHelp(@NotNull final SignatureHelpProvider provider,
                                     @NotNull final Set<Character> triggers,
                                     @NotNull final Set<Character> retriggers) {
            Objects.requireNonNull(provider, "provider");
            final Set<Character> copiedTriggers = triggerCharacters(triggers, "triggers");
            this.signatureHelpRetriggers = triggerCharacters(retriggers, "retriggers");
            this.signatureHelpTriggers = copiedTriggers;
            this.signatureHelpProvider = provider;
            return this;
        }

        /**
         * Replaces the whole-file and range formatting provider.
         *
         * @param provider the thread-safe formatting provider
         * @return this builder
         * @throws NullPointerException if {@code provider} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder formatting(@NotNull final FormattingProvider provider) {
            this.formattingProvider = Objects.requireNonNull(provider, "provider");
            return this;
        }

        /**
         * Replaces the provider of the language's own code actions.
         *
         * <p>The fixes that diagnostics carry are offered without it; {@link #quickFixes} changes how they look.
         *
         * @param provider the thread-safe code action provider
         * @param kinds the kinds that the provider offers, each including the more specific ones; an editor uses them
         *              to decide which entries its menus show, so an empty set hides nothing but leaves the menus
         *              general
         * @return this builder
         * @throws NullPointerException if an argument or a kind is {@code null}
         * @since 0.2.0
         */
        @NotNull
        @Contract(value = "_, _ -> this", mutates = "this")
        public Builder codeActions(@NotNull final CodeActionProvider provider,
                                   @NotNull final Set<CodeActionKind> kinds) {
            Objects.requireNonNull(provider, "provider");
            Objects.requireNonNull(kinds, "kinds");
            this.providedActionKinds = Set.copyOf(kinds);
            this.codeActionProvider = provider;
            return this;
        }

        /**
         * Replaces the policy for the fixes that diagnostics carry.
         *
         * <p>Without a policy an editor offers every fix that can be applied, marks none as preferred and has no
         * fix-all. To hide all of them, register {@code (context, diagnostic, suggestion) -> null}.
         *
         * @param policy the thread-safe policy
         * @return this builder
         * @throws NullPointerException if {@code policy} is {@code null}
         * @since 0.2.0
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder quickFixes(@NotNull final QuickFixPolicy policy) {
            this.quickFixPolicy = Objects.requireNonNull(policy, "policy");
            return this;
        }

        /**
         * Replaces the rename provider.
         *
         * @param provider the thread-safe rename provider
         * @return this builder
         * @throws NullPointerException if {@code provider} is {@code null}
         * @since 0.2.0
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder rename(@NotNull final RenameProvider provider) {
            this.renameProvider = Objects.requireNonNull(provider, "provider");
            return this;
        }

        /**
         * Takes an immutable snapshot of all configured capabilities.
         *
         * @return a new immutable language feature set
         * @throws IllegalStateException if no syntax provider was configured
         */
        @NotNull
        @CheckReturnValue
        @Contract("-> new")
        public LanguageFeatures build() {
            return new LanguageFeatures(this);
        }

        /**
         * Joins the kinds of the built-in fixes with those of the provider.
         *
         * @return an owned unmodifiable set in natural order
         * @since 0.2.0
         */
        @NotNull
        private Set<CodeActionKind> offeredActionKinds() {
            final TreeSet<CodeActionKind> kinds = new TreeSet<>(this.providedActionKinds);
            kinds.add(CodeActionKind.QUICK_FIX);
            if (this.quickFixPolicy != null) {
                kinds.add(CodeActionKind.SOURCE_FIX_ALL);
            }
            return Collections.unmodifiableSortedSet(kinds);
        }

        /**
         * Copies and validates trigger characters.
         *
         * @param triggers the characters to copy
         * @param name the parameter name, for the message
         * @return an unmodifiable copy in natural order
         * @throws NullPointerException if the set or a character is {@code null}
         * @throws IllegalArgumentException if a character is half of a surrogate pair
         * @since 0.2.0
         */
        @NotNull
        @Unmodifiable
        private static Set<Character> triggerCharacters(@NotNull final Set<Character> triggers,
                                                        @NotNull final String name) {
            final TreeSet<Character> copy = new TreeSet<>();
            for (final Character trigger : Objects.requireNonNull(triggers, name)) {
                if (Character.isSurrogate(Objects.requireNonNull(trigger, "trigger character"))) {
                    throw new IllegalArgumentException(String.format(Locale.ROOT,
                            "a trigger character must not be half of a surrogate pair: U+%04X", (int) trigger));
                }
                copy.add(trigger);
            }
            return Collections.unmodifiableSortedSet(copy);
        }
    }
}
