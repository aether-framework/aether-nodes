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
package de.splatgames.aether.nodes.examples.snippets.lsp;

import de.splatgames.aether.nodes.Language;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.ide.LanguageFeatures;
import de.splatgames.aether.nodes.ide.ParsedFile;
import de.splatgames.aether.nodes.ide.SyntaxProvider;
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.ide.navigation.Markup;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.nodes.lex.LexCodes;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lsp.LanguageServer;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentPositionParams;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;

/**
 * Supplies a compiled structure-and-navigation language-server example for public API JavaDoc.
 *
 * <p>The local lossless syntax fixture mirrors the tiny fixture in {@link ServerSnippets}; keeping it private makes the
 * public example's only language-facing setup the feature registration shown in the snippet region.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class StructureNavigationSnippets {

    /**
     * Complete kind mapping for the local snippet language.
     */
    @NotNull
    private static final EnumKinds<TinyKind> KINDS = EnumKinds.of(TinyKind.class);

    /**
     * Translation-local lossless lexer.
     */
    @NotNull
    private static final Lexer LEXER = context -> {
        if (context.eatIf(CharClass.ASCII_IDENT_START)) {
            context.eatWhile(CharClass.ASCII_IDENT_PART);
            return kind(TinyKind.IDENT);
        }
        if (context.eatIf(CharClass.HORIZONTAL_SPACE)) {
            context.eatWhile(CharClass.HORIZONTAL_SPACE);
            return kind(TinyKind.SPACE);
        }
        if (context.eat('\r')) {
            context.eat('\n');
            return kind(TinyKind.NEWLINE);
        }
        if (context.eat('\n')) {
            return kind(TinyKind.NEWLINE);
        }
        context.advanceCodePoint();
        context.error(LexCodes.UNEXPECTED_CHARACTER,
                LexCodes.UNEXPECTED_CHARACTER.template().bind(Arg.code("char", context.lexeme())));
        return kind(TinyKind.UNKNOWN);
    };

    /**
     * Reusable local lossless language.
     */
    @NotNull
    private static final Language TINY = Language.builder("tiny", KINDS, LEXER)
            .tree(kind(TinyKind.ROOT), TinyGrammar::new, TinyGrammar::file)
            .build();

    /**
     * Syntax-provider adapter used by the feature registration.
     */
    @NotNull
    private static final SyntaxProvider SYNTAX = (text, sources, unit, diagnostics, cancellation) ->
            new ParsedFile(text, TINY.parse(unit, diagnostics, cancellation));

    /**
     * Prevents construction of the snippet container.
     */
    private StructureNavigationSnippets() {
        throw new AssertionError("no instances");
    }

    /**
     * Registers one IDE hover provider and serves it through a complete in-memory LSP session.
     *
     * @return literal Markdown hover response
     */
    @NotNull
    public static String structureNavigationSession() {
        // @formatter:off
        // @start region="structureNavigationSession"
        final LanguageFeatures features = LanguageFeatures.builder("tiny")
                .fileExtensions("tiny")
                .syntax(SYNTAX)
                .hover((context, offset) -> new Hover(
                        TextRange.of(0, context.text().length()),
                        Markup.markdown("**" + context.text().asString() + "**")))
                .build();
        try (LspTestClient client = LspTestClient.start(LanguageServer.builder(features))) {
            client.initialize(ClientCapabilityPresets.vscodeLike());
            client.open("file:///example.tiny", "tiny", "word");
            final JsonValue hover = client.request("textDocument/hover", LspTextDocumentPositionParams.CODEC.encode(
                    new LspTextDocumentPositionParams(
                            new LspTextDocumentIdentifier("file:///example.tiny"), new LspPosition(0, 2))));
            client.shutdownAndExit();
            return Json.write(hover);
        }
        // @end
        // @formatter:on
    }

    /**
     * Resolves one enum declaration to its registered syntax kind.
     *
     * @param declaration tiny declaration
     * @return interned syntax kind
     */
    @NotNull
    private static SyntaxKind kind(@NotNull final TinyKind declaration) {
        return KINDS.kind(declaration);
    }

    /**
     * Declares the complete tiny token and tree vocabulary.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum TinyKind implements KindDeclaration {
        /**
         * Identifier token.
         */
        IDENT(KindSpec.token()),
        /**
         * Horizontal whitespace trivia.
         */
        SPACE(KindSpec.trivia()),
        /**
         * Line-break trivia.
         */
        NEWLINE(KindSpec.trivia()),
        /**
         * Required malformed-input token.
         */
        UNKNOWN(KindSpec.errorToken()),
        /**
         * Required EOF token.
         */
        EOF(KindSpec.eof()),
        /**
         * Document root node.
         */
        ROOT(KindSpec.node()),
        /**
         * Required parser-recovery node.
         */
        ERROR(KindSpec.errorNode());

        /**
         * Immutable declaration properties.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one declaration.
         *
         * @param spec immutable kind properties
         */
        TinyKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns immutable declaration properties.
         *
         * @return kind specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }

    /**
     * Retains every token in one document root.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TinyGrammar {
        /**
         * Active parser cursor.
         */
        @NotNull
        private final Parser parser;

        /**
         * Captures one active parser.
         *
         * @param parser active parser cursor
         */
        private TinyGrammar(@NotNull final Parser parser) {
            this.parser = parser;
        }

        /**
         * Consumes all tokens without discarding any source text.
         */
        private void file() {
            while (!this.parser.atEof()) {
                this.parser.bump();
            }
        }
    }
}
