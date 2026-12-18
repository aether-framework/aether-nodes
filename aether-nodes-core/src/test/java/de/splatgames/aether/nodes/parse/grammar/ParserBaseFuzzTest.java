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

package de.splatgames.aether.nodes.parse.grammar;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.NestingScope;
import de.splatgames.aether.nodes.parse.ParseEvents;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.ParseResult;
import de.splatgames.aether.nodes.parse.Parsing;
import de.splatgames.aether.nodes.parse.SyntaxError;
import de.splatgames.aether.nodes.parse.SyntaxSink;
import de.splatgames.aether.nodes.parse.TreeMode;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes the beginner grammar loops across value and event parser modes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ParserBaseFuzzTest {

    /**
     * Maximum bytes interpreted as one grammar program.
     */
    private static final int MAX_PROGRAM_LENGTH = 256;

    @FuzzTest
    @DisplayName("signature recovery terminates, preserves input and is mode-independent")
    void grammarIsTotalAndModeIndependent(@NotNull final FuzzedDataProvider data) {
        final byte[] program = data.consumeBytes(MAX_PROGRAM_LENGTH);
        final TokenBuffer tokens = tokenProgram(program);
        final ParseOptions eventOptions = ParseOptions.forTests().withTreeMode(TreeMode.EVENTS)
                .withRepeatedErrorThreshold(ParseOptions.MAX_REPEATED_ERROR_THRESHOLD);
        final ParseResult<List<String>> eventResult = Parsing.parse(
                tokens, eventOptions, Diagnostics.create(),
                parser -> new GrammarParsers.TestGrammar(parser, GrammarKind.KINDS),
                ParserBaseFuzzTest::parseProgram);
        final ParseResult<List<String>> valueResult = Parsing.parse(
                tokens, eventOptions.withTreeMode(TreeMode.NONE), Diagnostics.create(),
                parser -> new GrammarParsers.TestGrammar(parser, GrammarKind.KINDS),
                ParserBaseFuzzTest::parseProgram);
        final ParseEvents events = eventResult.events();
        final String firstDump = events.dump();

        assertThat(eventResult.aborted()).isFalse();
        assertThat(valueResult.aborted()).isFalse();
        assertThat(eventResult.diagnostics()).isEqualTo(valueResult.diagnostics());
        assertThat(eventResult.suppressedDiagnostics()).isEqualTo(valueResult.suppressedDiagnostics());
        assertThat(eventResult.endPosition()).isEqualTo(valueResult.endPosition());
        assertThat(eventResult.value()).doesNotContainNull();
        assertThat(valueResult.value()).doesNotContainNull();
        assertThat(events.replay(new TextSink(tokens))).isEqualTo(sourceText(tokens));
        assertThat(events.dump()).isEqualTo(firstDump);
    }

    /**
     * Parses repeated signature-shaped fragments and recovers every other token.
     *
     * @param grammar the active test grammar
     * @return all retained signatures in source order
     */
    @NotNull
    private static List<String> parseProgram(@NotNull final GrammarParsers.TestGrammar grammar) {
        final Marker root = grammar.exposedOpen();
        final List<String> values = new ArrayList<>();
        while (!grammar.exposedAtEof()) {
            if (grammar.exposedAt(GrammarKind.IDENT)) {
                values.add(parseSignature(grammar));
            } else {
                grammar.exposedBumpError("unexpected signature token");
            }
        }
        grammar.exposedComplete(root, GrammarKind.ROOT);
        return List.copyOf(values);
    }

    /**
     * Parses one return type, name and separated parameter list.
     *
     * @param grammar the active test grammar
     * @return the recovered signature spelling
     */
    @NotNull
    private static String parseSignature(@NotNull final GrammarParsers.TestGrammar grammar) {
        final String returnType = parseType(grammar);
        final String name = grammar.exposedTakeText(GrammarKind.IDENT);
        grammar.exposedExpect(GrammarKind.L_PAREN);
        final List<String> parameters = grammar.exposedSeparated(
                GrammarKind.COMMA, GrammarKind.R_PAREN,
                grammar.exposedSet(GrammarKind.IDENT), () -> parseParameter(grammar));
        grammar.exposedExpect(GrammarKind.R_PAREN);
        return returnType + " " + name + "(" + String.join(",", parameters) + ")";
    }

    /**
     * Parses one type/name parameter.
     *
     * @param grammar the active test grammar
     * @return the recovered parameter spelling
     */
    @NotNull
    private static String parseParameter(@NotNull final GrammarParsers.TestGrammar grammar) {
        return parseType(grammar) + " " + grammar.exposedTakeText(GrammarKind.IDENT);
    }

    /**
     * Parses one recursively generic identifier type with array suffixes.
     *
     * @param grammar the active test grammar
     * @return the recovered type spelling
     */
    @NotNull
    private static String parseType(@NotNull final GrammarParsers.TestGrammar grammar) {
        final StringBuilder text = new StringBuilder(grammar.exposedTakeText(GrammarKind.IDENT));
        if (grammar.exposedAt(GrammarKind.LT)) {
            try (final NestingScope scope = grammar.exposedNest()) {
                if (scope.overflowed()) {
                    return text.toString();
                }
                grammar.exposedExpect(GrammarKind.LT);
                final List<String> arguments = grammar.exposedSeparated(
                        GrammarKind.COMMA, GrammarKind.GT,
                        grammar.exposedSet(GrammarKind.IDENT), () -> parseType(grammar));
                grammar.exposedExpect(GrammarKind.GT);
                text.append('<').append(String.join(",", arguments)).append('>');
            }
        }
        while (grammar.exposedEat(GrammarKind.L_BRACKET)) {
            grammar.exposedExpect(GrammarKind.R_BRACKET);
            text.append("[]");
        }
        return text.toString();
    }

    /**
     * Builds a bounded token sequence from arbitrary bytes.
     *
     * @param program fuzz bytes selecting token kinds
     * @return a contiguous token buffer ending in EOF
     */
    @NotNull
    private static TokenBuffer tokenProgram(@NotNull final byte[] program) {
        final GrammarParsers.Piece[] pieces = new GrammarParsers.Piece[program.length];
        for (int index = 0; index < program.length; index++) {
            final GrammarKind declaration = switch (Byte.toUnsignedInt(program[index]) % 14) {
                case 0, 1 -> GrammarKind.IDENT;
                case 2 -> GrammarKind.COMMA;
                case 3 -> GrammarKind.R_PAREN;
                case 4 -> GrammarKind.L_PAREN;
                case 5 -> GrammarKind.SEMI;
                case 6 -> GrammarKind.NUMBER;
                case 7 -> GrammarKind.WHITESPACE;
                case 8 -> GrammarKind.VIRTUAL;
                case 9 -> GrammarKind.ERROR_TOKEN;
                case 10 -> GrammarKind.LT;
                case 11 -> GrammarKind.GT;
                case 12 -> GrammarKind.L_BRACKET;
                default -> GrammarKind.R_BRACKET;
            };
            final String text = switch (declaration) {
                case IDENT -> "x";
                case COMMA -> ",";
                case R_PAREN -> ")";
                case L_PAREN -> "(";
                case SEMI -> ";";
                case NUMBER -> "1";
                case WHITESPACE -> " ";
                case VIRTUAL -> "";
                case ERROR_TOKEN -> "?";
                case LT -> "<";
                case GT -> ">";
                case L_BRACKET -> "[";
                case R_BRACKET -> "]";
                default -> throw new AssertionError("unexpected fuzz token " + declaration);
            };
            pieces[index] = GrammarParsers.piece(declaration, text);
        }
        return GrammarParsers.buffer(pieces);
    }

    /**
     * Reconstructs the complete source spelling from raw tokens excluding zero-width EOF.
     *
     * @param tokens the token input
     * @return the concatenated source spelling
     */
    @NotNull
    private static String sourceText(@NotNull final TokenInput tokens) {
        final StringBuilder text = new StringBuilder();
        for (int index = 0; index < tokens.size(); index++) {
            text.append(tokens.text(index));
        }
        return text.toString();
    }

    /**
     * Replays token and trivia callbacks into their exact raw spelling.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TextSink implements SyntaxSink<String> {

        /**
         * Token input supplying source spellings for replay indices.
         */
        @NotNull
        private final TokenInput tokens;

        /**
         * Reconstructed source text in callback order.
         */
        @NotNull
        private final StringBuilder text = new StringBuilder();

        /**
         * Creates a replay sink over one token input.
         *
         * @param tokens the replay token input
         */
        private TextSink(@NotNull final TokenInput tokens) {
            this.tokens = tokens;
        }

        /**
         * Ignores structural node starts while preserving token callbacks.
         *
         * @param kind the started node kind
         */
        @Override
        public void startNode(@NotNull final SyntaxKind kind) {
        }

        /**
         * Appends every raw token spelling covered by one token event.
         *
         * @param kind the recorded token kind
         * @param firstIndex first raw token index
         * @param count consecutive raw token count
         */
        @Override
        public void token(@NotNull final SyntaxKind kind, final int firstIndex, final int count) {
            for (int index = firstIndex; index < firstIndex + count; index++) {
                this.text.append(this.tokens.text(index));
            }
        }

        /**
         * Appends one raw trivia spelling.
         *
         * @param index the raw trivia token index
         */
        @Override
        public void trivia(final int index) {
            this.text.append(this.tokens.text(index));
        }

        /**
         * Ignores diagnostics because they do not contribute source spelling.
         *
         * @param error the replayed syntax error
         */
        @Override
        public void error(@NotNull final SyntaxError error) {
        }

        /**
         * Ignores structural node finishes while preserving token callbacks.
         */
        @Override
        public void finishNode() {
        }

        /**
         * Returns the reconstructed complete spelling.
         *
         * @return the accumulated source text
         */
        @NotNull
        @Override
        public String finish() {
            return this.text.toString();
        }
    }
}
