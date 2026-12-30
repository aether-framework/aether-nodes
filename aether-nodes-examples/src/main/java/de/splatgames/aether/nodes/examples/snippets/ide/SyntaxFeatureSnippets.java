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
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.ParsedFile;
import de.splatgames.aether.nodes.ide.SyntaxProvider;
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.WorkspaceChange;
import de.splatgames.aether.nodes.ide.highlight.HighlightFilter;
import de.splatgames.aether.nodes.ide.highlight.HighlightKind;
import de.splatgames.aether.nodes.ide.highlight.HighlightLegend;
import de.splatgames.aether.nodes.ide.highlight.HighlightProvider;
import de.splatgames.aether.nodes.ide.highlight.TokenClassifier;
import de.splatgames.aether.nodes.ide.structure.DocumentLink;
import de.splatgames.aether.nodes.ide.structure.DocumentLinkProvider;
import de.splatgames.aether.nodes.ide.structure.DocumentSymbol;
import de.splatgames.aether.nodes.ide.structure.Folding;
import de.splatgames.aether.nodes.ide.structure.SelectionChain;
import de.splatgames.aether.nodes.ide.structure.SymbolKind;
import de.splatgames.aether.nodes.ide.structure.Symbols;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.LexCodes;
import de.splatgames.aether.nodes.lex.LexContext;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Map;

/**
 * Supplies complete syntax-highlighting and document-structure examples for public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SyntaxFeatureSnippets {

    /**
     * Comment-rich block fixture shared by the executable snippets.
     */
    private static final String TEXT = "a { # c\n  b }\n";

    /**
     * Registered declaration mapping for the block language.
     */
    @NotNull
    private static final EnumKinds<BlockKind> KINDS = EnumKinds.of(BlockKind.class);

    /**
     * Stateless lexer for names, braces, comments and whitespace.
     */
    @NotNull
    private static final Lexer LEXER = SyntaxFeatureSnippets::lex;

    /**
     * Reusable lossless block language.
     */
    @NotNull
    private static final Language BLOCKS = Language.builder("snippet-blocks", KINDS, LEXER)
            .tree(BlockKind.ROOT, Grammar::new, Grammar::file)
            .build();

    /**
     * Syntax-provider adapter shared by every example.
     */
    @NotNull
    private static final SyntaxProvider SYNTAX = (text, sources, unit, diagnostics, cancellation) ->
            new ParsedFile(text, BLOCKS.parse(unit, diagnostics, cancellation));

    /**
     * Prevents construction of the snippet container.
     */
    private SyntaxFeatureSnippets() {
        throw new AssertionError("no instances");
    }

    /**
     * Maps syntax kinds and returns the normalized highlights of the fixture.
     *
     * @return literal kind and range summaries in source order
     */
    @NotNull
    public static List<String> tokenClassifierMapping() {
        // @formatter:off
        // @start region="tokenClassifierMapping"
        final TokenClassifier classifier = TokenClassifier.builder()
                .map(kind(BlockKind.WORD), HighlightKind.VARIABLE)
                .map(kind(BlockKind.COMMENT), HighlightKind.COMMENT)
                .map(KindSet.of(kind(BlockKind.LBRACE), kind(BlockKind.RBRACE)), HighlightKind.OPERATOR)
                .build();
        final LanguageFeatures features = LanguageFeatures.builder("blocks")
                .syntax(SYNTAX)
                .highlighting(classifier)
                .build();
        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            final Analysis analysis = open(host, "mem:///highlight.blocks", TEXT);
            final FileId file = analysis.fileId(VfsPath.of("mem:///highlight.blocks"));
            return analysis.highlights(file, null, Cancellation.NONE).stream()
                    .map(token -> token.kind().name() + "@" + token.start() + ".." + token.end())
                    .toList();
        }
        // @end
        // @formatter:on
    }

    /**
     * Keeps nested blocks free of syntactic colours and returns the remaining highlights of the fixture.
     *
     * @return literal kind and range summaries in source order
     * @since 0.2.0
     */
    @NotNull
    public static List<String> highlightFilter() {
        final TokenClassifier classifier = TokenClassifier.builder()
                .map(kind(BlockKind.WORD), HighlightKind.VARIABLE)
                .map(KindSet.of(kind(BlockKind.LBRACE), kind(BlockKind.RBRACE)), HighlightKind.OPERATOR)
                .build();
        // @formatter:off
        // @start region="highlightFilter"
        final HighlightFilter nestedBlocks = (context, range) -> context.syntax().tree().root().children().stream()
                .flatMap(block -> block.children().stream())
                .map(SyntaxNode::range)
                .toList();
        final LanguageFeatures features = LanguageFeatures.builder("blocks")
                .syntax(SYNTAX)
                .highlighting(classifier, nestedBlocks)
                .build();
        // @end
        // @formatter:on
        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            final Analysis analysis = open(host, "mem:///filter.blocks", TEXT);
            final FileId file = analysis.fileId(VfsPath.of("mem:///filter.blocks"));
            return analysis.highlights(file, null, Cancellation.NONE).stream()
                    .map(token -> token.kind().name() + "@" + token.start() + ".." + token.end())
                    .toList();
        }
    }

    /**
     * Registers semantic highlighting and returns its emitted token summary.
     *
     * @return {@code "function@0..1"}
     */
    @NotNull
    public static String semanticHighlighting() {
        // @formatter:off
        // @start region="semanticHighlighting"
        final HighlightProvider provider = (context, range, sink) ->
                sink.token(0, 1, HighlightKind.FUNCTION, 0);
        final LanguageFeatures features = LanguageFeatures.builder("blocks")
                .syntax(SYNTAX)
                .semanticHighlighting(provider)
                .build();
        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            final Analysis analysis = open(host, "mem:///semantic.blocks", "a");
            final FileId file = analysis.fileId(VfsPath.of("mem:///semantic.blocks"));
            final var token = analysis.highlights(file, null, Cancellation.NONE).getFirst();
            return token.kind().name() + "@" + token.start() + ".." + token.end();
        }
        // @end
        // @formatter:on
    }

    /**
     * Registers a custom highlight kind and returns its legend position.
     *
     * @return {@code "domainType@24"}
     */
    @NotNull
    public static String customHighlightKinds() {
        // @formatter:off
        // @start region="customHighlightKinds"
        final HighlightKind domainType = HighlightKind.custom("domainType", HighlightKind.TYPE);
        final LanguageFeatures features = LanguageFeatures.builder("blocks")
                .syntax(SYNTAX)
                .customHighlightKinds(List.of(domainType))
                .build();
        final HighlightLegend legend = features.highlightLegend();
        return domainType.name() + "@" + legend.indexOf(domainType);
        // @end
        // @formatter:on
    }

    /**
     * Derives block folding ranges from node and closing-token kinds.
     *
     * @return literal normalized fold ranges
     */
    @NotNull
    public static List<String> foldingByNodeKinds() {
        // @formatter:off
        // @start region="foldingByNodeKinds"
        final LanguageFeatures features = LanguageFeatures.builder("blocks")
                .syntax(SYNTAX)
                .folding(Folding.byNodeKinds(
                        KindSet.of(kind(BlockKind.BLOCK)),
                        KindSet.of(kind(BlockKind.RBRACE))))
                .build();
        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            final Analysis analysis = open(host, "mem:///folding.blocks", TEXT);
            final FileId file = analysis.fileId(VfsPath.of("mem:///folding.blocks"));
            return analysis.folding(file, Cancellation.NONE).stream()
                    .map(range -> range.start() + ".." + range.end())
                    .toList();
        }
        // @end
        // @formatter:on
    }

    /**
     * Derives a nested symbol hierarchy from block names.
     *
     * @return {@code "a/b"}
     */
    @NotNull
    public static String symbolsByNodeKinds() {
        // @formatter:off
        // @start region="symbolsByNodeKinds"
        final LanguageFeatures features = LanguageFeatures.builder("blocks")
                .syntax(SYNTAX)
                .symbols(Symbols.byNodeKinds(
                        Map.of(kind(BlockKind.BLOCK), SymbolKind.NAMESPACE),
                        KindSet.of(kind(BlockKind.WORD))))
                .build();
        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            final Analysis analysis = open(host, "mem:///symbols.blocks", TEXT);
            final FileId file = analysis.fileId(VfsPath.of("mem:///symbols.blocks"));
            final DocumentSymbol outer = analysis.symbols(file, Cancellation.NONE).getFirst();
            return outer.name() + "/" + outer.children().getFirst().name();
        }
        // @end
        // @formatter:on
    }

    /**
     * Reads a tree-derived selection chain at the nested name.
     *
     * @return literal innermost-to-outermost ranges
     */
    @NotNull
    public static List<String> selectionRangesChain() {
        // @formatter:off
        // @start region="selectionRangesChain"
        final LanguageFeatures features = LanguageFeatures.builder("blocks")
                .syntax(SYNTAX)
                .build();
        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            final Analysis analysis = open(host, "mem:///selection.blocks", TEXT);
            final FileId file = analysis.fileId(VfsPath.of("mem:///selection.blocks"));
            final SelectionChain chain = analysis.selectionRanges(
                    file, new int[]{10}, Cancellation.NONE).getFirst();
            return chain.ranges().stream()
                    .map(range -> range.start() + ".." + range.end())
                    .toList();
        }
        // @end
        // @formatter:on
    }

    /**
     * Registers an internal document link and returns its target path.
     *
     * @return {@code "mem:///defs/a.blocks"}
     */
    @NotNull
    public static String documentLinks() {
        // @formatter:off
        // @start region="documentLinks"
        final DocumentLinkProvider provider = context -> List.of(new DocumentLink(
                de.splatgames.aether.nodes.source.text.TextRange.of(0, 1),
                VfsPath.of("mem:///defs/a.blocks"), null, "Open declaration"));
        final LanguageFeatures features = LanguageFeatures.builder("blocks")
                .syntax(SYNTAX)
                .links(provider)
                .build();
        try (AnalysisHost host = AnalysisHost.builder(features).build()) {
            final Analysis analysis = open(host, "mem:///links.blocks", "a");
            final FileId file = analysis.fileId(VfsPath.of("mem:///links.blocks"));
            final DocumentLink link = analysis.links(file, Cancellation.NONE).getFirst();
            return link.target().value();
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
     * Resolves one declaration to its registered syntax kind.
     *
     * @param declaration the block-language declaration
     * @return the interned kind
     */
    @NotNull
    private static SyntaxKind kind(@NotNull final BlockKind declaration) {
        return KINDS.kind(declaration);
    }

    /**
     * Scans one block-language token or trivia piece.
     *
     * @param context the active lexer context
     * @return the consumed kind
     */
    @NotNull
    private static SyntaxKind lex(@NotNull final LexContext context) {
        if (context.eatIf(CharClass.ASCII_IDENT_START)) {
            context.eatWhile(CharClass.ASCII_IDENT_PART);
            return kind(BlockKind.WORD);
        }
        if (context.eat('{')) {
            return kind(BlockKind.LBRACE);
        }
        if (context.eat('}')) {
            return kind(BlockKind.RBRACE);
        }
        if (context.eat('#')) {
            while (!context.atEnd() && context.peek() != '\r' && context.peek() != '\n') {
                context.advance();
            }
            return kind(BlockKind.COMMENT);
        }
        if (context.eat('\r')) {
            context.eat('\n');
            return kind(BlockKind.NEWLINE);
        }
        if (context.eat('\n')) {
            return kind(BlockKind.NEWLINE);
        }
        if (context.eatIf(CharClass.HORIZONTAL_SPACE)) {
            context.eatWhile(CharClass.HORIZONTAL_SPACE);
            return kind(BlockKind.SPACE);
        }
        context.advanceCodePoint();
        context.error(LexCodes.UNEXPECTED_CHARACTER,
                LexCodes.UNEXPECTED_CHARACTER.template().bind(Arg.code("char", context.lexeme())));
        return kind(BlockKind.ERR);
    }

    /**
     * Declares the complete block-language vocabulary.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum BlockKind implements KindDeclaration {
        /**
         * Name token.
         */
        WORD(KindSpec.token()),
        /**
         * Opening brace token.
         */
        LBRACE(KindSpec.fixed("{")),
        /**
         * Closing brace token.
         */
        RBRACE(KindSpec.fixed("}")),
        /**
         * Horizontal-space trivia.
         */
        SPACE(KindSpec.trivia()),
        /**
         * Newline trivia.
         */
        NEWLINE(KindSpec.trivia()),
        /**
         * Line-comment trivia.
         */
        COMMENT(KindSpec.comment()),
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
         * Named block node.
         */
        BLOCK(KindSpec.node()),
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
         * @param spec the declaration properties
         */
        BlockKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns declaration properties.
         *
         * @return the immutable specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }

    /**
     * Parses names as optionally braced nested blocks.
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
         * @param parser the active parser
         */
        private Grammar(@NotNull final Parser parser) {
            this.parser = parser;
        }

        /**
         * Parses a complete block file with recovery.
         */
        private void file() {
            while (!this.parser.atEof()) {
                if (this.parser.at(kind(BlockKind.WORD))) {
                    this.item();
                } else {
                    this.parser.bumpError("unexpected token");
                }
            }
        }

        /**
         * Parses one named optional-brace block.
         */
        private void item() {
            final Marker block = this.parser.open();
            this.parser.bump();
            if (this.parser.eat(kind(BlockKind.LBRACE))) {
                while (!this.parser.atEof() && !this.parser.at(kind(BlockKind.RBRACE))) {
                    if (this.parser.at(kind(BlockKind.WORD))) {
                        this.item();
                    } else {
                        this.parser.bumpError("unexpected token");
                    }
                }
                this.parser.expect(kind(BlockKind.RBRACE));
            }
            block.complete(kind(BlockKind.BLOCK));
        }
    }
}
