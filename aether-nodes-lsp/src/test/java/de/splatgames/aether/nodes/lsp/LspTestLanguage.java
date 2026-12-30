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

package de.splatgames.aether.nodes.lsp;

import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.ParsedFile;
import de.splatgames.aether.nodes.ide.SyntaxProvider;
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceEdit;
import de.splatgames.aether.nodes.ide.assist.CodeAction;
import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import de.splatgames.aether.nodes.ide.assist.CodeActionProvider;
import de.splatgames.aether.nodes.ide.assist.CodeActionRequest;
import de.splatgames.aether.nodes.ide.assist.QuickFix;
import de.splatgames.aether.nodes.ide.completion.CompletionDetails;
import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.nodes.ide.completion.CompletionKind;
import de.splatgames.aether.nodes.ide.completion.CompletionList;
import de.splatgames.aether.nodes.ide.completion.CompletionProvider;
import de.splatgames.aether.nodes.ide.completion.CompletionTrigger;
import de.splatgames.aether.nodes.ide.diagnostics.DiagnosticsProvider;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.ide.highlight.HighlightFilter;
import de.splatgames.aether.nodes.ide.highlight.HighlightKind;
import de.splatgames.aether.nodes.ide.highlight.TokenClassifier;
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.ide.navigation.Markup;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.nodes.ide.structure.DocumentLink;
import de.splatgames.aether.nodes.ide.structure.DocumentSymbol;
import de.splatgames.aether.nodes.ide.structure.FoldingKind;
import de.splatgames.aether.nodes.ide.structure.FoldingRange;
import de.splatgames.aether.nodes.ide.structure.SymbolKind;

import de.splatgames.aether.nodes.Language;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.LexCodes;
import de.splatgames.aether.nodes.lex.LexContext;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.ModeTable;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Defines the tiny lossless language shared by language-server tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LspTestLanguage {

    /**
     * Registered declarations and vocabulary.
     */
    @NotNull
    static final EnumKinds<TestKind> KINDS = EnumKinds.of(TestKind.class);

    /**
     * Stateless translation-local lexer suitable for incremental relexing.
     */
    @NotNull
    static final Lexer LEXER = LspTestLanguage::lex;

    /**
     * Reusable lossless test language.
     */
    @NotNull
    static final Language LANGUAGE = Language.builder("host-test", KINDS, LEXER)
            .tree(TestKind.ROOT, Grammar::new, Grammar::file)
            .build();

    /**
     * Syntax-provider adapter used by ordinary host fixtures.
     */
    @NotNull
    static final SyntaxProvider SYNTAX = (text, sources, unit, diagnostics, cancellation) ->
            new ParsedFile(text, LANGUAGE.parse(unit, diagnostics, cancellation));

    /**
     * Text of a document that reports an error in {@link #UNREADABLE_PATH} with {@link #includeFeatures(String)}.
     */
    @NotNull
    public static final String UNREADABLE_INCLUDE = "include the unreadable";

    /**
     * Included file whose text a loader refuses. The check of a file that reports into it fails then, because the
     * position of the error is unknown.
     */
    @NotNull
    public static final VfsPath UNREADABLE_PATH = VfsPath.of("file:///ws/unreadable.tiny");

    /**
     * Included-file identity used by provenance and diagnostics fixtures.
     */
    @NotNull
    static final VfsPath INCLUDED_PATH = VfsPath.of("file:///ws/included.tiny");

    /**
     * Prevents construction of the fixture holder.
     */
    private LspTestLanguage() {
    }

    /**
     * Creates ordinary language features without an additional diagnostics provider.
     *
     * @return a fresh immutable feature registration
     */
    @NotNull
    public static LanguageFeatures features() {
        return LanguageFeatures.builder("tiny")
                .fileExtensions("tiny")
                .syntax(SYNTAX)
                .build();
    }

    /**
     * Creates language features with deterministic word and plus-token highlighting.
     *
     * @return a fresh immutable highlighting feature registration
     */
    @NotNull
    public static LanguageFeatures highlightingFeatures() {
        final TokenClassifier classifier = TokenClassifier.builder()
                .map(kind(TestKind.WORD), HighlightKind.VARIABLE)
                .map(kind(TestKind.PLUS), HighlightKind.OPERATOR)
                .build();
        return LanguageFeatures.builder("tiny")
                .fileExtensions("tiny")
                .syntax(SYNTAX)
                .highlighting(classifier)
                .build();
    }

    /**
     * Creates language features that colour words and block comments except where a filter forbids it.
     *
     * @param filter the filter to register next to the classifier
     * @return a fresh immutable highlighting feature registration
     */
    @NotNull
    public static LanguageFeatures filteredFeatures(@NotNull final HighlightFilter filter) {
        final TokenClassifier classifier = TokenClassifier.builder()
                .map(kind(TestKind.WORD), HighlightKind.VARIABLE)
                .map(kind(TestKind.COMMENT), HighlightKind.COMMENT)
                .build();
        return baseBuilder().highlighting(classifier, filter).build();
    }

    /**
     * Creates language features with deterministic folding, symbol and document-link providers.
     *
     * @return a fresh immutable structure feature registration
     */
    @NotNull
    public static LanguageFeatures structureFeatures() {
        return addStructure(baseBuilder()).build();
    }

    /**
     * Creates language features with deterministic hover, definition, references and formatting providers.
     *
     * @return a fresh immutable navigation feature registration
     */
    @NotNull
    public static LanguageFeatures navigationFeatures() {
        return addNavigation(baseBuilder()).build();
    }

    /**
     * Creates language features with every structure, navigation and formatting provider.
     *
     * @return a fresh immutable registration for every non-highlighting request feature
     */
    @NotNull
    public static LanguageFeatures allFeatures() {
        return addNavigation(addStructure(baseBuilder())).build();
    }

    /**
     * Creates language features that offer two words at the caret, one of them with details on demand.
     *
     * @return a fresh immutable completion feature registration
     */
    @NotNull
    public static LanguageFeatures completionFeatures() {
        return baseBuilder().completion(new Words(), Set.of('.', '[', '#')).build();
    }

    /**
     * Returns features with fixes and own actions.
     *
     * <p>Every plus sign is a problem whose preferred fix removes it, alone or with all others. The provider offers
     * {@code Shout}, which writes the file in upper case, and {@code Measure}, which computes its edit when it is
     * picked and puts the length of the text before it.
     *
     * @return feature set with a diagnostics provider, a quick-fix policy and a code action provider
     */
    @NotNull
    public static LanguageFeatures codeActionFeatures() {
        return baseBuilder()
                .diagnostics(LspTestLanguage::reportPlusSigns)
                .quickFixes((context, diagnostic, suggestion) ->
                        QuickFix.of(suggestion).withPreferred(true).withFixAll(true))
                .codeActions(new TestActions(), Set.of(CodeActionKind.REFACTOR_REWRITE))
                .build();
    }

    /**
     * Returns features that rename a word in every open file and in some closed ones.
     *
     * @param closed files that are searched although they need not be open
     * @return feature set with a rename provider
     */
    @NotNull
    public static LanguageFeatures renameFeatures(@NotNull final VfsPath... closed) {
        return baseBuilder().rename(new WordRename(List.of(closed))).build();
    }

    /**
     * Returns features that show behind every word how often it stands in the open files.
     *
     * @return feature set with an inlay hint provider
     */
    @NotNull
    public static LanguageFeatures hintFeatures() {
        return baseBuilder().inlayHints(new WordHints()).build();
    }

    /**
     * Reports every plus sign with a fix that removes it.
     *
     * @param context file context
     * @param diagnostics receiver of the diagnostics
     */
    static void reportPlusSigns(@NotNull final FeatureContext context, @NotNull final Diagnostics diagnostics) {
        final String text = context.text().asString();
        for (int at = text.indexOf('+'); at >= 0; at = text.indexOf('+', at + 1)) {
            diagnostics.emit(plusSign(context.unit(), at));
        }
    }

    /**
     * Creates the problem of one plus sign.
     *
     * @param unit source unit with the sign
     * @param at offset of the sign
     * @return warning with a machine-applicable fix
     */
    @NotNull
    static Diagnostic plusSign(@NotNull final SourceUnit unit, final int at) {
        return Diagnostic.builder(Severity.WARNING, Message.text("stray plus"))
                .primary(unit.span(at, at + 1), null)
                .build()
                .withSuggestions(List.of(Suggestion.of(Message.text("remove the plus"),
                        Applicability.MACHINE_APPLICABLE, List.of(TextEdit.delete(unit.span(at, at + 1))))));
    }

    /**
     * Starts the common tiny-language builder.
     *
     * @return a fresh builder with syntax and file extension configured
     */
    @NotNull
    private static LanguageFeatures.Builder baseBuilder() {
        return LanguageFeatures.builder("tiny")
                .fileExtensions("tiny")
                .syntax(SYNTAX);
    }

    /**
     * Adds deterministic structure providers to one builder.
     *
     * @param builder target feature builder
     * @return the supplied builder
     */
    @NotNull
    private static LanguageFeatures.Builder addStructure(@NotNull final LanguageFeatures.Builder builder) {
        return builder
                .folding(context -> List.of(new FoldingRange(
                        0, context.text().length(), FoldingKind.REGION, "...")))
                .symbols(context -> List.of(DocumentSymbol.builder(
                                "doc", SymbolKind.KEY,
                                TextRange.of(0, context.text().length()),
                                TextRange.of(0, 1))
                        .deprecated(true)
                        .build()))
                .links(context -> List.of(new DocumentLink(
                        TextRange.of(0, 1), VfsPath.of("file:///ws/other.tiny"), null, "open other")));
    }

    /**
     * Adds deterministic navigation and formatting providers to one builder.
     *
     * @param builder target feature builder
     * @return the supplied builder
     */
    @NotNull
    private static LanguageFeatures.Builder addNavigation(@NotNull final LanguageFeatures.Builder builder) {
        return builder
                .hover((context, offset) -> new Hover(
                        TextRange.of(offset, offset), Markup.markdown("offset " + offset)))
                .definition((context, offset) -> {
                    final FileId target = context.analysis().fileId(VfsPath.of("file:///ws/target.tiny"));
                    return target == null ? List.of() : List.of(new NavigationTarget(
                            target, TextRange.of(0, 2), TextRange.of(0, 1)));
                })
                .references((context, offset, includeDeclaration) -> includeDeclaration
                        ? List.of(
                                new FileRange(context.file(), TextRange.of(0, 1)),
                                new FileRange(context.file(), TextRange.of(offset, offset)))
                        : List.of(new FileRange(context.file(), TextRange.of(offset, offset))))
                .formatting((context, options) ->
                        context.text().asString().replace("\t", options.indentUnit()));
    }

    /**
     * Creates features that emit a fixed diagnostic with the current document text as its payload.
     *
     * @return a fresh immutable feature registration
     */
    @NotNull
    public static LanguageFeatures payloadFeatures() {
        final DiagnosticsProvider provider = (context, diagnostics) -> diagnostics.emit(
                Diagnostic.builder(de.splatgames.aether.nodes.diagnostic.Severity.WARNING,
                                de.splatgames.aether.nodes.diagnostic.message.Message.text("payload"))
                        .payload(context.text().asString())
                        .build());
        return LanguageFeatures.builder("tiny")
                .fileExtensions("tiny")
                .syntax(SYNTAX)
                .diagnostics(provider)
                .build();
    }

    /**
     * Creates features whose {@code include} fixture text reports one error from an included file.
     *
     * @return a fresh immutable include-provenance feature registration
     */
    @NotNull
    public static LanguageFeatures includeFeatures() {
        return includeFeatures("!");
    }

    /**
     * Creates features whose {@code include} fixture text reports one error from an included file with supplied text.
     *
     * <p>The text {@link #UNREADABLE_INCLUDE} does the same with {@link #UNREADABLE_PATH}.
     *
     * @param includedContents text of the synthetic included file containing one {@code !}
     * @return a fresh immutable include-provenance feature registration
     * @throws NullPointerException if {@code includedContents} is {@code null}
     * @throws IllegalArgumentException if {@code includedContents} contains no {@code !}
     */
    @NotNull
    public static LanguageFeatures includeFeatures(@NotNull final String includedContents) {
        Objects.requireNonNull(includedContents, "includedContents");
        final int errorStart = includedContents.indexOf('!');
        if (errorStart < 0) {
            throw new IllegalArgumentException("includedContents must contain !");
        }
        final SyntaxProvider syntax = (text, sources, unit, diagnostics, cancellation) -> {
            final VfsPath target = text.asString().equals("include") ? INCLUDED_PATH
                    : text.asString().equals(UNREADABLE_INCLUDE) ? UNREADABLE_PATH : null;
            if (target != null) {
                final SourceText includedText = SourceText.of(target.value(), includedContents);
                final SourceUnit included = sources.addIncluded(
                        unit.span(0, text.length()), includedText, target.resource());
                diagnostics.emit(Diagnostic.error(included.span(errorStart, errorStart + 1), "included error"));
            }
            return new ParsedFile(text, LANGUAGE.parse(unit, diagnostics, cancellation));
        };
        return LanguageFeatures.builder("tiny")
                .fileExtensions("tiny")
                .syntax(syntax)
                .build();
    }

    /**
     * Creates lexer options that record all incremental columns.
     *
     * @return fresh options with a fresh mode table
     */
    @NotNull
    static LexOptions relexOptions() {
        return LexOptions.defaults()
                .withStates(ModeTable.create(LexOptions.defaults().initialModes()))
                .withLookahead(true);
    }

    /**
     * Scans one tiny-language token.
     *
     * @param context the active lexer context
     * @return the consumed token kind
     */
    @NotNull
    private static SyntaxKind lex(@NotNull final LexContext context) {
        Objects.requireNonNull(context, "context");
        if (context.eatIf(CharClass.ASCII_IDENT_START)) {
            context.eatWhile(CharClass.ASCII_IDENT_PART);
            return kind(TestKind.WORD);
        }
        if (context.eat('+')) {
            return kind(TestKind.PLUS);
        }
        if (context.eat('!')) {
            return kind(TestKind.BANG);
        }
        if (context.eat('\r')) {
            context.eat('\n');
            return kind(TestKind.NEWLINE);
        }
        if (context.eat('\n')) {
            return kind(TestKind.NEWLINE);
        }
        if (context.eatIf(CharClass.HORIZONTAL_SPACE)) {
            context.eatWhile(CharClass.HORIZONTAL_SPACE);
            return kind(TestKind.SPACE);
        }
        if (context.eat("/*")) {
            while (!context.atEnd() && !context.eat("*/")) {
                context.advanceCodePoint();
            }
            return kind(TestKind.COMMENT);
        }
        context.advanceCodePoint();
        context.error(LexCodes.UNEXPECTED_CHARACTER,
                LexCodes.UNEXPECTED_CHARACTER.template().bind(Arg.code("char", context.lexeme())));
        return kind(TestKind.ERROR_TOKEN);
    }

    /**
     * Resolves one declaration to its registered kind.
     *
     * @param declaration the enum declaration
     * @return the interned syntax kind
     */
    @NotNull
    private static SyntaxKind kind(@NotNull final TestKind declaration) {
        return KINDS.kind(declaration);
    }

    /**
     * Offers the words {@code alpha} and {@code beta} in place of the word around the caret.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class Words implements CompletionProvider {

        /**
         * Offers both words.
         *
         * @param context active context
         * @param offset caret offset
         * @param trigger trigger of the request
         * @return both words
         */
        @NotNull
        @Override
        public CompletionList complete(@NotNull final FeatureContext context, final int offset,
                                       @NotNull final CompletionTrigger trigger) {
            return CompletionList.of(CompletionList.wordRange(context.text(), offset, Character::isLetter), List.of(
                    CompletionItem.of("alpha", CompletionKind.KEYWORD)
                            .withDetail("word").withPreselected(true).withData("alpha"),
                    CompletionItem.of("beta", CompletionKind.TYPE_PARAMETER)
                            .withDocumentation(Markup.markdown("**old**")).withInsertText("beta()")
                            .withFilterText("b").withDeprecated(true)));
        }

        /**
         * Names the data and the current text.
         *
         * @param context active context
         * @param data item data
         * @return details for any data
         */
        @NotNull
        @Override
        public CompletionDetails resolve(@NotNull final FeatureContext context, @NotNull final String data) {
            return CompletionDetails.of().withDetail(data + " in " + context.text().asString())
                    .withDocumentation(Markup.markdown('*' + data + '*'));
        }
    }

    /**
     * Declares the complete tiny-language vocabulary.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    enum TestKind implements KindDeclaration {
        /**
         * Identifier-like word token.
         */
        WORD(KindSpec.token()),
        /**
         * Plus operator token.
         */
        PLUS(KindSpec.fixed("+")),
        /**
         * Token that deliberately triggers one parser error.
         */
        BANG(KindSpec.fixed("!")),
        /**
         * Horizontal trivia.
         */
        SPACE(KindSpec.trivia()),
        /**
         * CR, LF or CRLF trivia.
         */
        NEWLINE(KindSpec.trivia()),
        /**
         * Block-comment trivia that can span lines.
         */
        COMMENT(KindSpec.comment()),
        /**
         * Malformed-character token.
         */
        ERROR_TOKEN(KindSpec.errorToken()),
        /**
         * Required end-of-file token.
         */
        EOF(KindSpec.eof()),
        /**
         * Lossless document root.
         */
        ROOT(KindSpec.node()),
        /**
         * Required parser fallback node.
         */
        ERROR_NODE(KindSpec.errorNode());

        /**
         * Immutable declaration properties.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one declaration.
         *
         * @param spec the immutable declaration properties
         */
        TestKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns immutable declaration properties.
         *
         * @return the declaration specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }

    /**
     * Consumes all significant tokens and reports a parser error for every bang token.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Grammar {

        /**
         * Active parser cursor.
         */
        @NotNull
        private final Parser parser;

        /**
         * Captures one active parser.
         *
         * @param parser the active parser cursor
         */
        private Grammar(@NotNull final Parser parser) {
            this.parser = parser;
        }

        /**
         * Consumes the complete document without recursion.
         */
        private void file() {
            while (!this.parser.atEof()) {
                if (this.parser.at(kind(TestKind.BANG))) {
                    this.parser.expected("word");
                    this.parser.errorExpected();
                }
                this.parser.bump();
            }
        }
    }

    /**
     * Offers one complete and one lazy action.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class TestActions implements CodeActionProvider {

        /**
         * Creates the provider.
         */
        private TestActions() {
        }

        /**
         * Offers both actions for every range.
         *
         * @param context file context
         * @param request ignored request
         * @param diagnostics ignored diagnostics
         * @return the two actions
         */
        @NotNull
        @Override
        public List<CodeAction> actions(@NotNull final FeatureContext context,
                                        @NotNull final CodeActionRequest request,
                                        @NotNull final List<FileDiagnostic> diagnostics) {
            final String text = context.text().asString();
            return List.of(
                    CodeAction.of("Shout", CodeActionKind.REFACTOR_REWRITE, WorkspaceEdit.of(context.file(), List.of(
                            new TextReplacement(TextRange.of(0, text.length()), text.toUpperCase(Locale.ROOT) + ".")))),
                    CodeAction.lazy("Measure", CodeActionKind.of("refactor.measure"), "length"));
        }

        /**
         * Puts the length of the text before it.
         *
         * @param context file context
         * @param data data of the picked action
         * @return the edit
         */
        @NotNull
        @Override
        public WorkspaceEdit resolve(@NotNull final FeatureContext context, @NotNull final String data) {
            return WorkspaceEdit.of(context.file(), List.of(new TextReplacement(
                    TextRange.of(0, 0), data + '=' + context.text().length() + ';')));
        }
    }
}
