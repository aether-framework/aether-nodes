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

package de.splatgames.aether.nodes.parse;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenInput;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.ArrayList;
import java.util.List;

import static de.splatgames.aether.nodes.parse.TestParsers.kind;
import static de.splatgames.aether.nodes.parse.TestParsers.piece;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes recovery and speculation against termination, losslessness and rewind invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ParserResilienceFuzzTest {

    /**
     * Maximum token or operation bytes interpreted from one fuzz input.
     */
    private static final int MAX_PROGRAM_LENGTH = 128;

    /**
     * Recovery boundaries used by the bundled list grammar.
     */
    @NotNull
    private static final KindSet RECOVERY = KindSet.of(
            kind(ParseKind.COMMA), kind(ParseKind.SEMI), kind(ParseKind.R_PAREN));

    @FuzzTest
    @DisplayName("bounded list recovery terminates losslessly and matches value-mode diagnostics")
    void recoveryTerminates(@NotNull final FuzzedDataProvider data) {
        final byte[] program = data.consumeBytes(MAX_PROGRAM_LENGTH);
        final TokenBuffer tokens = tokenProgram(program);
        final ParseOptions eventOptions = ParseOptions.forTests().withTreeMode(TreeMode.EVENTS).withMaxNesting(8);
        final ParseResult<Void> eventResult = Parsing.parseTree(tokens, kind(ParseKind.ROOT), eventOptions,
                Diagnostics.create(), parser -> parser, ParserResilienceFuzzTest::parseListProgram);
        final ParseOptions valueOptions = eventOptions.withTreeMode(TreeMode.NONE);
        final ParseResult<Integer> valueResult = Parsing.parse(tokens, valueOptions, Diagnostics.create(),
                parser -> parser, parser -> {
                    parseListProgram(parser);
                    return parser.position();
                });
        final ParseEvents events = eventResult.events();

        assertThat(eventResult.aborted()).isFalse();
        assertThat(valueResult.aborted()).isFalse();
        assertThat(eventResult.diagnostics()).isEqualTo(valueResult.diagnostics());
        assertThat(eventResult.suppressedDiagnostics()).isEqualTo(valueResult.suppressedDiagnostics());
        assertThat(eventResult.status()).isEqualTo(valueResult.status());
        assertThat(eventResult.endPosition()).isEqualTo(valueResult.endPosition());
        assertThat(events.replay(new CoverageSink())).isEqualTo(significantRaw(tokens));
        assertThat(events.dump()).isEqualTo(events.dump());
    }

    @FuzzTest
    @DisplayName("bounded speculative operation programs restore state and commit only surviving diagnostics")
    void speculationRestoresState(@NotNull final FuzzedDataProvider data) {
        final byte[] program = data.consumeBytes(MAX_PROGRAM_LENGTH);
        final TokenBuffer tokens = fixedSpeculationTokens();
        final Diagnostics diagnostics = Diagnostics.create();
        final ParseOptions options = ParseOptions.forTests().withTreeMode(TreeMode.EVENTS)
                .withRepeatedErrorThreshold(ParseOptions.MAX_REPEATED_ERROR_THRESHOLD);
        final Parser parser = Parser.create(tokens, options, diagnostics);
        final Marker root = parser.open();
        final List<CompletedMarker> completed = new ArrayList<>();
        final List<FuzzFrame> frames = new ArrayList<>();

        for (final byte rawOperation : program) {
            final int operation = Byte.toUnsignedInt(rawOperation);
            try {
                applySpeculationOperation(parser, operation, completed, frames);
            } catch (final GrammarException expectedContractRejection) {
                assertThat(expectedContractRejection.code()).isIn(
                        ParseCodes.GRAMMAR_CONTRACT_VIOLATED,
                        ParseCodes.NO_PROGRESS,
                        ParseCodes.OUT_OF_FUEL);
            }
        }
        while (!frames.isEmpty()) {
            frames.removeLast().checkpoint().close();
        }
        root.complete(kind(ParseKind.ROOT));
        final ParseEvents events = parser.finish();
        final DiagnosticList retained = diagnostics.finish();

        assertThat(events.replay(new CoverageSink())).isEqualTo(significantRaw(tokens));
        assertThat(events.dump()).isEqualTo(events.dump());
        assertThat(retained).containsExactlyElementsOf(parser.submittedDiagnostics());
    }

    /**
     * Drives a small iterative parenthesized-list grammar with recovery and nesting guards.
     *
     * @param parser the active parser
     */
    private static void parseListProgram(@NotNull final Parser parser) {
        final List<NestingScope> nesting = new ArrayList<>();
        try (RecoveryScope ignored = parser.recoverAt(RECOVERY)) {
            while (!parser.atEof()) {
                if (parser.at(kind(ParseKind.IDENT)) || parser.at(kind(ParseKind.COMMA))
                        || parser.at(kind(ParseKind.SEMI))) {
                    parser.bump();
                } else if (parser.at(kind(ParseKind.L_PAREN))) {
                    final NestingScope scope = parser.nest();
                    if (!scope.overflowed()) {
                        parser.bump();
                        nesting.add(scope);
                    } else {
                        scope.close();
                    }
                } else if (parser.at(kind(ParseKind.R_PAREN))) {
                    if (nesting.isEmpty()) {
                        parser.bumpError("unmatched closing parenthesis");
                    } else {
                        parser.bump();
                        nesting.removeLast().close();
                    }
                } else {
                    parser.recover("unexpected list token");
                }
            }
        } finally {
            while (!nesting.isEmpty()) {
                nesting.removeLast().close();
            }
        }
    }

    /**
     * Applies one bounded speculative parser operation while keeping external handles consistent with rewind.
     *
     * @param parser the active event parser
     * @param operation the unsigned operation byte
     * @param completed surviving completed markers
     * @param frames open checkpoint frames
     */
    private static void applySpeculationOperation(@NotNull final Parser parser, final int operation,
                                                   @NotNull final List<CompletedMarker> completed,
                                                   @NotNull final List<FuzzFrame> frames) {
        switch (operation % 12) {
            case 0 -> {
                if (frames.size() < 8) {
                    frames.add(new FuzzFrame(parser.checkpoint(), completed.size()));
                }
            }
            case 1 -> {
                if (!frames.isEmpty() && !frames.getLast().checkpoint().isRewound()) {
                    final FuzzFrame frame = frames.getLast();
                    parser.rewind(frame.checkpoint());
                    while (completed.size() > frame.completedCount()) {
                        completed.removeLast();
                    }
                }
            }
            case 2 -> {
                if (!frames.isEmpty()) {
                    frames.removeLast().checkpoint().close();
                }
            }
            case 3 -> {
                if (!parser.atEof()) {
                    parser.bump();
                }
            }
            case 4 -> parser.expect(kind(ParseKind.IDENT));
            case 5 -> parser.bumpError("speculative unexpected token");
            case 6 -> completed.add(parser.open().complete(kind(ParseKind.EXPR)));
            case 7 -> parser.open().abandon();
            case 8 -> {
                if (!completed.isEmpty()) {
                    completed.add(completed.getLast().precede().complete(kind(ParseKind.BINARY)));
                }
            }
            case 9 -> {
                try (RecoveryScope ignored = parser.recoverAt(KindSet.of(kind(ParseKind.COMMA)))) {
                    parser.atRecovery();
                }
            }
            case 10 -> parser.expected("expression");
            default -> parser.recover("speculative recovery");
        }
    }

    /**
     * Builds a bounded token stream from arbitrary bytes.
     *
     * @param program the fuzz bytes
     * @return a contiguous token buffer ending in EOF
     */
    @NotNull
    private static TokenBuffer tokenProgram(@NotNull final byte[] program) {
        final TestParsers.Piece[] pieces = new TestParsers.Piece[program.length];
        for (int index = 0; index < program.length; index++) {
            final ParseKind declaration = switch (Byte.toUnsignedInt(program[index]) % 8) {
                case 0 -> ParseKind.IDENT;
                case 1 -> ParseKind.L_PAREN;
                case 2 -> ParseKind.R_PAREN;
                case 3 -> ParseKind.COMMA;
                case 4 -> ParseKind.SEMI;
                case 5 -> ParseKind.STAR;
                case 6 -> ParseKind.WHITESPACE;
                default -> ParseKind.NUMBER;
            };
            final String text = declaration == ParseKind.WHITESPACE ? " "
                    : declaration == ParseKind.L_PAREN ? "("
                    : declaration == ParseKind.R_PAREN ? ")"
                    : declaration == ParseKind.COMMA ? ","
                    : declaration == ParseKind.SEMI ? ";"
                    : declaration == ParseKind.STAR ? "*"
                    : declaration == ParseKind.NUMBER ? "1" : "a";
            pieces[index] = piece(declaration, text);
        }
        return TestParsers.buffer(pieces);
    }

    /**
     * Builds a fixed significant sequence long enough for rewound consumption programs.
     *
     * @return sixteen identifiers followed by EOF
     */
    @NotNull
    private static TokenBuffer fixedSpeculationTokens() {
        final TestParsers.Piece[] pieces = new TestParsers.Piece[16];
        for (int index = 0; index < pieces.length; index++) {
            pieces[index] = piece(ParseKind.IDENT, "a");
        }
        return TestParsers.buffer(pieces);
    }

    /**
     * Collects the expected significant raw-token indices, including EOF.
     *
     * @param tokens the token input
     * @return indices in replay order
     */
    @NotNull
    private static List<Integer> significantRaw(@NotNull final TokenInput tokens) {
        final List<Integer> result = new ArrayList<>();
        for (int index = 0; index < tokens.size(); index++) {
            if (!tokens.kind(index).isTrivia()) {
                result.add(index);
            }
        }
        return result;
    }

    /**
     * Couples a parser checkpoint to the external completed-marker list size it captured.
     *
     * @param checkpoint the open parser checkpoint
     * @param completedCount the surviving completed-marker count at capture
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record FuzzFrame(@NotNull Checkpoint checkpoint, int completedCount) {
    }

    /**
     * Collects raw significant-token coverage from one event replay.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CoverageSink implements SyntaxSink<List<Integer>> {

        /**
         * Significant raw indices observed in replay order.
         */
        @NotNull
        private final List<Integer> rawIndices = new ArrayList<>();

        /**
         * Ignores one balanced node start.
         *
         * @param kind the started node kind
         */
        @Override
        public void startNode(@NotNull final SyntaxKind kind) {
        }

        /**
         * Records every raw token represented by one callback.
         *
         * @param kind the recorded token kind
         * @param firstIndex the first raw token index
         * @param count the represented raw-token count
         */
        @Override
        public void token(@NotNull final SyntaxKind kind, final int firstIndex, final int count) {
            for (int index = 0; index < count; index++) {
                this.rawIndices.add(firstIndex + index);
            }
        }

        /**
         * Ignores one balanced node finish.
         */
        @Override
        public void finishNode() {
        }

        /**
         * Returns an immutable coverage snapshot.
         *
         * @return significant raw indices in replay order
         */
        @NotNull
        @Override
        public List<Integer> finish() {
            return List.copyOf(this.rawIndices);
        }
    }
}
