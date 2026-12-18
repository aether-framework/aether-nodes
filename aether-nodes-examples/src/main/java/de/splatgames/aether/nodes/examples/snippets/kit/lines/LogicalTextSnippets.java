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

package de.splatgames.aether.nodes.examples.snippets.kit.lines;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kit.lines.Continuation;
import de.splatgames.aether.nodes.kit.lines.LineLimits;
import de.splatgames.aether.nodes.kit.lines.lexing.LogicalText;
import de.splatgames.aether.nodes.lex.LexContext;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Provides the compiled joined-route example for {@link LogicalText}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LogicalTextSnippets {

    /**
     * Kinds used by the compact example lexer.
     */
    private static final EnumKinds<Kind> KINDS = EnumKinds.of(Kind.class);

    /**
     * Prevents instantiation of the snippet holder.
     *
     * @throws AssertionError always
     */
    private LogicalTextSnippets() {
        throw new AssertionError("no instances");
    }

    /**
     * Registers joined logical text, tokenizes it and maps one token back to physical source.
     *
     * @return the joined text and physical span named by the result comments
     */
    @NotNull
    public static Result logicalTextRegister() {
        // @formatter:off
        // @start region="logicalTextRegister"
        final SourceMap sources = SourceMap.create();
        final SourceUnit physical = sources.addRoot(SourceText.of("app.conf", "key = va\\\nlue\n"));
        final Diagnostics diagnostics = Diagnostics.create();
        final LogicalText logical = LogicalText.of(
                physical, Continuation.backslash(), LineLimits.defaults(), diagnostics);
        final SourceUnit joined = logical.register();
        final Lexer lexer = Lexer.of(KINDS, (@NotNull final LexContext context) -> {
            if (context.atEnd()) {
                return Kind.EOF;
            }
            if (Character.isLetter(context.peek())) {
                do {
                    context.advance();
                } while (Character.isLetter(context.peek()));
                return Kind.IDENT;
            }
            context.advance();
            return context.lexemeEquals(" ") ? Kind.WS : Kind.OTHER;
        });
        final TokenBuffer tokens = Tokenizer.tokenize(joined, KINDS.vocabulary(), lexer);
        final Span physicalSpan = logical.toSourceSpan(tokens.start(4), tokens.end(4));
        // logical.text() -> "key = value\n"
        // physical span -> 6..13
        // @end
        // @formatter:on
        return new Result(logical.text(), physicalSpan);
    }

    /**
     * Values asserted by the compiled joined-route snippet test.
     *
     * @param text the joined logical text
     * @param physicalSpan the physical span of the {@code value} token
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Result(@NotNull String text, @NotNull Span physicalSpan) {

        /**
         * Rejects null result components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Result {
            Objects.requireNonNull(text, "text");
            Objects.requireNonNull(physicalSpan, "physicalSpan");
        }
    }

    /**
     * Kinds required by the compact joined-route lexer.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum Kind implements KindDeclaration {

        /**
         * Identifier token.
         */
        IDENT(KindSpec.token()),

        /**
         * Whitespace trivia.
         */
        WS(KindSpec.trivia()),

        /**
         * Other punctuation or terminator token.
         */
        OTHER(KindSpec.token()),

        /**
         * Required lexer error token.
         */
        ERROR(KindSpec.errorToken()),

        /**
         * Required syntax error node.
         */
        ERROR_NODE(KindSpec.errorNode()),

        /**
         * End-of-input token.
         */
        EOF(KindSpec.eof());

        /**
         * Registry metadata for the kind.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Associates a kind with its registry metadata.
         *
         * @param spec the kind metadata
         */
        Kind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns the registry metadata.
         *
         * @return the kind metadata
         */
        @Override
        @NotNull
        public KindSpec spec() {
            return this.spec;
        }
    }
}
