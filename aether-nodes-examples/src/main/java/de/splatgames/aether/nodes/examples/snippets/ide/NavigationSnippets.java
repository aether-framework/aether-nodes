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

package de.splatgames.aether.nodes.examples.snippets.ide;

import de.splatgames.aether.nodes.Language;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.ide.Analysis;
import de.splatgames.aether.nodes.ide.AnalysisHost;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.ParsedFile;
import de.splatgames.aether.nodes.ide.SyntaxProvider;
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceChange;
import de.splatgames.aether.nodes.ide.completion.CompletionDetails;
import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.nodes.ide.completion.CompletionKind;
import de.splatgames.aether.nodes.ide.completion.CompletionList;
import de.splatgames.aether.nodes.ide.completion.CompletionProvider;
import de.splatgames.aether.nodes.ide.completion.CompletionTrigger;
import de.splatgames.aether.nodes.ide.format.FormattingOptions;
import de.splatgames.aether.nodes.ide.format.FormattingProvider;
import de.splatgames.aether.nodes.ide.navigation.DefinitionProvider;
import de.splatgames.aether.nodes.ide.navigation.DocumentHighlight;
import de.splatgames.aether.nodes.ide.navigation.DocumentHighlightKind;
import de.splatgames.aether.nodes.ide.navigation.DocumentHighlightProvider;
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.ide.navigation.HoverProvider;
import de.splatgames.aether.nodes.ide.navigation.Markup;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.nodes.ide.navigation.ReferencesProvider;
import de.splatgames.aether.nodes.ide.signature.Signature;
import de.splatgames.aether.nodes.ide.signature.SignatureHelp;
import de.splatgames.aether.nodes.ide.signature.SignatureHelpProvider;
import de.splatgames.aether.nodes.ide.signature.SignatureHelpTrigger;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.LexCodes;
import de.splatgames.aether.nodes.lex.LexContext;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Supplies complete navigation, completion and formatting examples for public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class NavigationSnippets {

    /**
     * Registered declaration mapping for the tiny word language.
     */
    @NotNull
    private static final EnumKinds<WordKind> KINDS = EnumKinds.of(WordKind.class);

    /**
     * Stateless lexer for words and whitespace.
     */
    @NotNull
    private static final Lexer LEXER = NavigationSnippets::lex;

    /**
     * Reusable lossless word language.
     */
    @NotNull
    private static final Language WORDS = Language.builder("snippet-words", KINDS, LEXER)
            .tree(WordKind.ROOT, Grammar::new, Grammar::file)
            .build();

    /**
     * Syntax-provider adapter shared by every example, also by those for code actions and rename.
     */
    @NotNull
    static final SyntaxProvider SYNTAX = (text, sources, unit, diagnostics, cancellation) ->
            new ParsedFile(text, WORDS.parse(unit, diagnostics, cancellation));

    /**
     * Prevents construction of the snippet container.
     */
    private NavigationSnippets() {
        throw new AssertionError("no instances");
    }

    /**
     * Registers word hover and returns its literal range and content.
     *
     * @return {@code "2..5 word bcd"}
     */
    @NotNull
    public static String hoverAtOffset() {
        // @formatter:off
        // @start region="hoverAtOffset"
        final HoverProvider provider = (context, offset) -> {
            final SyntaxToken word = wordAt(context, offset);
            return word == null ? null : new Hover(
                    word.range(), Markup.plaintext("word " + word.text()));
        };
        final LanguageFeatures features = LanguageFeatures.builder("words")
                .syntax(SYNTAX)
                .hover(provider)
                .build();
        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            final Analysis analysis = open(host, "mem:///hover.words", "a bcd a");
            final FileId file = analysis.fileId(VfsPath.of("mem:///hover.words"));
            final Hover hover = analysis.hover(new FilePosition(file, 2), Cancellation.NONE);
            return hover.range().start() + ".." + hover.range().end()
                    + " " + hover.contents().value();
        }
        // @end
        // @formatter:on
    }

    /**
     * Registers definition lookup and returns the first matching word.
     *
     * @return literal definition ranges
     */
    @NotNull
    public static List<String> definitionTargets() {
        // @formatter:off
        // @start region="definitionTargets"
        final DefinitionProvider provider = (context, offset) -> {
            final SyntaxToken selected = wordAt(context, offset);
            if (selected == null) {
                return List.of();
            }
            return words(context).stream()
                    .filter(token -> token.kind().equals(kind(WordKind.WORD)))
                    .filter(token -> token.text().equals(selected.text()))
                    .findFirst()
                    .map(token -> List.of(NavigationTarget.of(context.file(), token.range())))
                    .orElseGet(List::of);
        };
        final LanguageFeatures features = LanguageFeatures.builder("words")
                .syntax(SYNTAX)
                .definition(provider)
                .build();
        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            final Analysis analysis = open(host, "mem:///definition.words", "a bcd a");
            final FileId file = analysis.fileId(VfsPath.of("mem:///definition.words"));
            return analysis.definition(new FilePosition(file, 6), Cancellation.NONE).stream()
                    .map(target -> target.focusRange().start() + ".." + target.focusRange().end())
                    .toList();
        }
        // @end
        // @formatter:on
    }

    /**
     * Registers reversed reference discovery and returns host-sorted ranges.
     *
     * @return literal sorted reference ranges
     */
    @NotNull
    public static List<String> referencesSorted() {
        // @formatter:off
        // @start region="referencesSorted"
        final ReferencesProvider provider = (context, offset, includeDeclaration) -> {
            final SyntaxToken selected = wordAt(context, offset);
            if (selected == null) {
                return List.of();
            }
            return words(context).stream()
                    .filter(token -> token.kind().equals(kind(WordKind.WORD)))
                    .filter(token -> token.text().equals(selected.text()))
                    .map(token -> new FileRange(context.file(), token.range()))
                    .toList()
                    .reversed();
        };
        final LanguageFeatures features = LanguageFeatures.builder("words")
                .syntax(SYNTAX)
                .references(provider)
                .build();
        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            final Analysis analysis = open(host, "mem:///references.words", "a bcd a");
            final FileId file = analysis.fileId(VfsPath.of("mem:///references.words"));
            return analysis.references(new FilePosition(file, 6), true, Cancellation.NONE).stream()
                    .map(reference -> reference.range().start() + ".." + reference.range().end())
                    .toList();
        }
        // @end
        // @formatter:on
    }

    /**
     * Registers only reference discovery and returns the document highlights derived from it.
     *
     * @return literal highlight summaries with kind and range
     */
    @NotNull
    public static List<String> documentHighlightsFromReferences() {
        // @formatter:off
        // @start region="documentHighlightsFromReferences"
        final ReferencesProvider references = (context, offset, includeDeclaration) -> {
            final SyntaxToken selected = wordAt(context, offset);
            if (selected == null) {
                return List.of();
            }
            final List<FileRange> found = words(context).stream()
                    .filter(token -> token.kind().equals(kind(WordKind.WORD)))
                    .filter(token -> token.text().equals(selected.text()))
                    .map(token -> new FileRange(context.file(), token.range()))
                    .toList();
            return includeDeclaration ? found : found.subList(1, found.size());
        };
        final LanguageFeatures features = LanguageFeatures.builder("words")
                .syntax(SYNTAX)
                .references(references)
                .build();
        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            final Analysis analysis = open(host, "mem:///derived.words", "a bcd a");
            final FileId file = analysis.fileId(VfsPath.of("mem:///derived.words"));
            return analysis.documentHighlights(new FilePosition(file, 6), Cancellation.NONE).stream()
                    .map(highlight -> highlight.kind() + "@"
                            + highlight.range().start() + ".." + highlight.range().end())
                    .toList();
        }
        // @end
        // @formatter:on
    }

    /**
     * Registers a document-highlight provider that classifies the first occurrence as a write.
     *
     * @return literal highlight summaries with kind and range
     */
    @NotNull
    public static List<String> documentHighlightKinds() {
        // @formatter:off
        // @start region="documentHighlightKinds"
        final DocumentHighlightProvider provider = (context, offset) -> {
            final SyntaxToken selected = wordAt(context, offset);
            if (selected == null) {
                return List.of();
            }
            final List<DocumentHighlight> highlights = new ArrayList<>();
            for (final SyntaxToken token : words(context)) {
                if (token.kind().equals(kind(WordKind.WORD)) && token.text().equals(selected.text())) {
                    highlights.add(new DocumentHighlight(token.range(), highlights.isEmpty()
                            ? DocumentHighlightKind.WRITE : DocumentHighlightKind.READ));
                }
            }
            return highlights;
        };
        final LanguageFeatures features = LanguageFeatures.builder("words")
                .syntax(SYNTAX)
                .documentHighlights(provider)
                .build();
        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            final Analysis analysis = open(host, "mem:///highlights.words", "a bcd a");
            final FileId file = analysis.fileId(VfsPath.of("mem:///highlights.words"));
            return analysis.documentHighlights(new FilePosition(file, 6), Cancellation.NONE).stream()
                    .map(highlight -> highlight.kind() + "@"
                            + highlight.range().start() + ".." + highlight.range().end())
                    .toList();
        }
        // @end
        // @formatter:on
    }

    /**
     * Registers completion of two names and returns the replaced word and the first proposal.
     *
     * @return {@code "2..4 port"}
     * @since 0.2.0
     */
    @NotNull
    public static String completionAtCaret() {
        // @formatter:off
        // @start region="completionAtCaret"
        final CompletionProvider provider = (context, offset, trigger) -> {
            final TextRange word = CompletionList.wordRange(
                    context.text(), offset, Character::isJavaIdentifierPart);
            return CompletionList.of(word, List.of(
                    CompletionItem.of("port", CompletionKind.PROPERTY).withDetail("int"),
                    CompletionItem.of("host", CompletionKind.PROPERTY).withDetail("string")));
        };
        final LanguageFeatures features = LanguageFeatures.builder("words")
                .syntax(SYNTAX)
                .completion(provider, Set.of('.'))
                .build();
        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            final Analysis analysis = open(host, "mem:///completion.words", "a po");
            final FileId file = analysis.fileId(VfsPath.of("mem:///completion.words"));
            final CompletionList list = analysis.completion(
                    new FilePosition(file, 4), CompletionTrigger.invoked(), Cancellation.NONE);
            return list.range().start() + ".." + list.range().end() + " " + list.items().getFirst().label();
        }
        // @end
        // @formatter:on
    }

    /**
     * Writes a signature piece by piece and returns its label and the place of its second parameter.
     *
     * @return {@code "clamp(value: int, maximum: int): int 18..30"}
     * @since 0.2.0
     */
    @NotNull
    public static String signatureFromPieces() {
        // @formatter:off
        // @start region="signatureFromPieces"
        final Signature signature = Signature.builder()
                .text("clamp(")
                .parameter("value: int")
                .text(", ")
                .parameter("maximum: int", Markup.markdown("The *largest* result."))
                .text("): int")
                .build();
        final TextRange maximum = signature.parameters().get(1).label();
        return signature.label() + " " + maximum.start() + ".." + maximum.end();
        // @end
        // @formatter:on
    }

    /**
     * Registers signature help for one function and returns its label and the active parameter behind a comma.
     *
     * @return {@code "max(a: int, b: int) 1"}
     * @since 0.2.0
     */
    @NotNull
    public static String signatureHelpAtCaret() {
        // @formatter:off
        // @start region="signatureHelpAtCaret"
        final Signature max = Signature.builder()
                .text("max(").parameter("a: int").text(", ").parameter("b: int").text(")")
                .build();
        final SignatureHelpProvider provider = (context, offset, trigger) -> {
            final String before = context.text().asString().substring(0, offset);
            final int call = before.lastIndexOf("max(");
            if (call < 0 || before.indexOf(')', call) >= 0) {
                return null;
            }
            final long commas = before.substring(call).chars()
                    .filter(character -> character == ',').count();
            final SignatureHelp help = SignatureHelp.of(List.of(max), 0);
            return commas < max.parameters().size() ? help.withActiveParameter((int) commas) : help;
        };
        final LanguageFeatures features = LanguageFeatures.builder("words")
                .syntax(SYNTAX)
                .signatureHelp(provider, Set.of('(', ','))
                .build();
        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            final Analysis analysis = open(host, "mem:///signature.words", "max(1, ");
            final FileId file = analysis.fileId(VfsPath.of("mem:///signature.words"));
            final SignatureHelp help = analysis.signatureHelp(
                    new FilePosition(file, 7), SignatureHelpTrigger.character(','), Cancellation.NONE);
            return help.signatures().getFirst().label() + " " + help.activeParameter();
        }
        // @end
        // @formatter:on
    }

    /**
     * Registers an item whose documentation is loaded on selection and returns that documentation.
     *
     * @return {@code "The port to **listen** on."}
     * @since 0.2.0
     */
    @NotNull
    public static String completionResolve() {
        // @formatter:off
        // @start region="completionResolve"
        final CompletionProvider provider = new CompletionProvider() {
            @NotNull
            @Override
            public CompletionList complete(@NotNull final FeatureContext context, final int offset,
                                           @NotNull final CompletionTrigger trigger) {
                return CompletionList.of(TextRange.empty(offset), List.of(
                        CompletionItem.of("port", CompletionKind.PROPERTY).withData("option:port")));
            }

            @Nullable
            @Override
            public CompletionDetails resolve(@NotNull final FeatureContext context,
                                             @NotNull final String data) {
                return data.equals("option:port")
                        ? CompletionDetails.of()
                                .withDocumentation(Markup.markdown("The port to **listen** on."))
                        : null;
            }
        };
        final LanguageFeatures features = LanguageFeatures.builder("words")
                .syntax(SYNTAX)
                .completion(provider)
                .build();
        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            final Analysis analysis = open(host, "mem:///resolve.words", "");
            final FileId file = analysis.fileId(VfsPath.of("mem:///resolve.words"));
            final CompletionItem selected = analysis.completion(
                    new FilePosition(file, 0), CompletionTrigger.invoked(), Cancellation.NONE)
                    .items().getFirst();
            final CompletionDetails details = analysis.resolveCompletion(
                    file, selected.data(), Cancellation.NONE);
            return details == null ? "gone" : details.documentation().value();
        }
        // @end
        // @formatter:on
    }

    /**
     * Registers an item that adds an import when it is accepted and returns the text of that edit.
     *
     * @return {@code "import max"} and a line feed
     * @since 0.2.0
     */
    @NotNull
    public static String completionEdits() {
        // @formatter:off
        // @start region="completionEdits"
        final CompletionProvider provider = new CompletionProvider() {
            @NotNull
            @Override
            public CompletionList complete(@NotNull final FeatureContext context, final int offset,
                                           @NotNull final CompletionTrigger trigger) {
                return CompletionList.of(
                        CompletionList.wordRange(context.text(), offset, Character::isLetter),
                        List.of(CompletionItem.of("max", CompletionKind.FUNCTION)
                                .withData("max").withLazyEdits(true)));
            }

            @NotNull
            @Override
            public CompletionDetails resolve(@NotNull final FeatureContext context,
                                             @NotNull final String data) {
                return CompletionDetails.of().withAdditionalEdits(List.of(
                        new TextReplacement(TextRange.empty(0), "import " + data + "\n")));
            }
        };
        final LanguageFeatures features = LanguageFeatures.builder("words")
                .syntax(SYNTAX)
                .completion(provider)
                .build();
        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            final Analysis analysis = open(host, "mem:///edits.words", "\nma");
            final FileId file = analysis.fileId(VfsPath.of("mem:///edits.words"));
            final CompletionDetails details = analysis.resolveCompletion(
                    file, "max", Cancellation.NONE);
            return details.additionalEdits().getFirst().newText();
        }
        // @end
        // @formatter:on
    }

    /**
     * Creates an item that leaves the caret between its parentheses.
     *
     * @return {@code "max() 4"}
     * @since 0.2.0
     */
    @NotNull
    public static String completionCaret() {
        // @formatter:off
        // @start region="completionCaret"
        final CompletionItem item = CompletionItem.of("max", CompletionKind.FUNCTION)
                .withInsertText("max()")
                .withCaret(4);
        return item.insertText() + " " + item.caret();
        // @end
        // @formatter:on
    }

    /**
     * Registers a formatter and returns minimal whole-file replacements.
     *
     * @return literal replacement summaries
     */
    @NotNull
    public static List<String> formatReplacements() {
        // @formatter:off
        // @start region="formatReplacements"
        final FormattingProvider provider = (context, options) ->
                context.text().asString().replaceAll(" +", " ");
        final LanguageFeatures features = LanguageFeatures.builder("words")
                .syntax(SYNTAX)
                .formatting(provider)
                .build();
        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            final Analysis analysis = open(host, "mem:///format.words", "a  b\nc\n");
            final FileId file = analysis.fileId(VfsPath.of("mem:///format.words"));
            return analysis.format(file, null, FormattingOptions.defaults(), Cancellation.NONE).stream()
                    .map(edit -> edit.range().start() + ".." + edit.range().end()
                            + " -> " + edit.newText().replace("\n", "\\n"))
                    .toList();
        }
        // @end
        // @formatter:on
    }

    /**
     * Requests range formatting and returns only the touched third-line hunk.
     *
     * @return literal range replacement summaries
     */
    @NotNull
    public static List<String> rangeFormatting() {
        // @formatter:off
        // @start region="rangeFormatting"
        final FormattingProvider provider = (context, options) ->
                context.text().asString().replaceAll(" +", " ");
        final LanguageFeatures features = LanguageFeatures.builder("words")
                .syntax(SYNTAX)
                .formatting(provider)
                .build();
        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            final Analysis analysis = open(host, "mem:///range-format.words", "a  b\nx\nc  d\n");
            final FileId file = analysis.fileId(VfsPath.of("mem:///range-format.words"));
            return analysis.format(file, TextRange.of(8, 9),
                            FormattingOptions.defaults(), Cancellation.NONE).stream()
                    .map(edit -> edit.range().start() + ".." + edit.range().end()
                            + " -> " + edit.newText().replace("\n", "\\n"))
                    .toList();
        }
        // @end
        // @formatter:on
    }

    /**
     * Maps a syntax span and returns the definition target derived from it.
     *
     * @return literal mapped definition ranges
     */
    @NotNull
    public static List<String> locateSpan() {
        // @formatter:off
        // @start region="locateSpan"
        final DefinitionProvider provider = (context, offset) -> {
            final SyntaxToken word = wordAt(context, offset);
            if (word == null) {
                return List.of();
            }
            final FileRange located = context.locate(
                    context.unit().span(word.range().start(), word.range().end()));
            return located == null ? List.of()
                    : List.of(NavigationTarget.of(located.file(), located.range()));
        };
        final LanguageFeatures features = LanguageFeatures.builder("words")
                .syntax(SYNTAX)
                .definition(provider)
                .build();
        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            final Analysis analysis = open(host, "mem:///locate.words", "a bcd a");
            final FileId file = analysis.fileId(VfsPath.of("mem:///locate.words"));
            return analysis.definition(new FilePosition(file, 2), Cancellation.NONE).stream()
                    .map(target -> target.focusRange().start() + ".." + target.focusRange().end())
                    .toList();
        }
        // @end
        // @formatter:on
    }

    /**
     * Opens one overlay and returns the resulting analysis snapshot.
     *
     * @param host the open host
     * @param path the canonical overlay path
     * @param text the overlay text
     * @return the new current analysis
     */
    @NotNull
    private static Analysis open(@NotNull final AnalysisHost host, @NotNull final String path,
                                 @NotNull final String text) {
        host.apply(WorkspaceChange.builder()
                .setOverlay(VfsPath.of(path), text, List.of())
                .build());
        return host.snapshot();
    }

    /**
     * Finds the word token containing a current-text offset.
     *
     * @param context active feature context
     * @param offset UTF-16 caret offset
     * @return the containing word, or {@code null}
     */
    @Nullable
    private static SyntaxToken wordAt(@NotNull final FeatureContext context, final int offset) {
        return words(context).stream()
                .filter(token -> token.range().contains(offset))
                .findFirst()
                .orElse(null);
    }

    /**
     * Collects descendant word tokens in source order.
     *
     * @param context active feature context
     * @return immutable word tokens in source order
     */
    @NotNull
    static List<SyntaxToken> words(@NotNull final FeatureContext context) {
        final ArrayList<SyntaxToken> result = new ArrayList<>();
        for (final SyntaxToken token : context.syntax().tree().root().descendantTokens()) {
            if (token.kind().equals(kind(WordKind.WORD))) {
                result.add(token);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Resolves one declaration to its registered syntax kind.
     *
     * @param declaration word-language declaration
     * @return interned syntax kind
     * @throws NullPointerException if {@code declaration} is {@code null}
     */
    @NotNull
    private static SyntaxKind kind(@NotNull final WordKind declaration) {
        return KINDS.kind(Objects.requireNonNull(declaration, "declaration"));
    }

    /**
     * Scans one word-language token or trivia piece.
     *
     * @param context active lexer context
     * @return consumed kind
     * @throws NullPointerException if {@code context} is {@code null}
     */
    @NotNull
    private static SyntaxKind lex(@NotNull final LexContext context) {
        Objects.requireNonNull(context, "context");
        if (context.eatIf(CharClass.ASCII_IDENT_START)) {
            context.eatWhile(CharClass.ASCII_IDENT_PART);
            return kind(WordKind.WORD);
        }
        if (context.eat('\r')) {
            context.eat('\n');
            return kind(WordKind.NEWLINE);
        }
        if (context.eat('\n')) {
            return kind(WordKind.NEWLINE);
        }
        if (context.eatIf(CharClass.HORIZONTAL_SPACE)) {
            context.eatWhile(CharClass.HORIZONTAL_SPACE);
            return kind(WordKind.SPACE);
        }
        context.advanceCodePoint();
        context.error(LexCodes.UNEXPECTED_CHARACTER,
                LexCodes.UNEXPECTED_CHARACTER.template().bind(Arg.code("char", context.lexeme())));
        return kind(WordKind.ERR);
    }

    /**
     * Declares the complete word-language vocabulary.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum WordKind implements KindDeclaration {
        /**
         * Word token.
         */
        WORD(KindSpec.token()),
        /**
         * Horizontal-space trivia.
         */
        SPACE(KindSpec.trivia()),
        /**
         * Newline trivia.
         */
        NEWLINE(KindSpec.trivia()),
        /**
         * Malformed-character token.
         */
        ERR(KindSpec.errorToken()),
        /**
         * Required EOF token.
         */
        EOF(KindSpec.eof()),
        /**
         * Document root node.
         */
        ROOT(KindSpec.node()),
        /**
         * Word node.
         */
        ITEM(KindSpec.node()),
        /**
         * Recovery node.
         */
        ERROR(KindSpec.errorNode());

        /**
         * Immutable declaration properties.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Captures declaration properties.
         *
         * @param spec declaration properties
         */
        WordKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns declaration properties.
         *
         * @return immutable specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }

    /**
     * Parses every word as one item node.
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
         * Captures one parser cursor.
         *
         * @param parser active parser
         */
        private Grammar(@NotNull final Parser parser) {
            this.parser = parser;
        }

        /**
         * Parses a complete word file with recovery.
         */
        private void file() {
            while (!this.parser.atEof()) {
                if (this.parser.at(kind(WordKind.WORD))) {
                    final Marker item = this.parser.open();
                    this.parser.bump();
                    item.complete(kind(WordKind.ITEM));
                } else {
                    this.parser.bumpError("unexpected token");
                }
            }
        }
    }
}
