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
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenInput;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Fuzzes parser operation programs against event-shape, replay-coverage and value-mode equivalence invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ParserEventsFuzzTest {

    /**
     * Maximum operation bytes interpreted from one fuzz input.
     */
    private static final int MAX_PROGRAM_LENGTH = 256;

    /**
     * Fixed mixed significant/trivia input shared by both targets.
     */
    @NotNull
    private static final TokenBuffer TOKENS = createTokens();

    @FuzzTest
    @DisplayName("arbitrary bounded parser operations either reject a contract or produce well-formed events")
    void eventsRemainWellFormed(@NotNull final FuzzedDataProvider data) {
        final byte[] program = data.consumeBytes(MAX_PROGRAM_LENGTH);
        final Diagnostics diagnostics = Diagnostics.create();
        final Parser parser = Parser.create(TOKENS, ParseOptions.forTests().withTreeMode(TreeMode.EVENTS), diagnostics);
        final Marker root = parser.open();
        final List<Marker> markers = new ArrayList<>();
        final List<CompletedMarker> completed = new ArrayList<>();

        for (int offset = 0; offset < program.length; offset++) {
            final int operation = Byte.toUnsignedInt(program[offset]);
            try {
                applyArbitrary(parser, operation, markers, completed);
            } catch (final RuntimeException failure) {
                assertAllowed(failure);
            }
        }
        for (int index = markers.size() - 1; index >= 0; index--) {
            try {
                markers.get(index).abandon();
            } catch (final RuntimeException failure) {
                assertAllowed(failure);
            }
        }

        final ParseEvents events;
        try {
            root.complete(TestParsers.kind(ParseKind.ROOT));
            events = parser.finish();
        } catch (final RuntimeException failure) {
            assertAllowed(failure);
            return;
        }

        final List<Integer> actualRaw = events.replay(new CoverageSink());
        final List<Integer> expectedRaw = significantRaw(TOKENS);
        assertThat(actualRaw).isEqualTo(expectedRaw);
        assertThat(events.dump()).isEqualTo(events.dump());
        assertThat(events.replay(SyntaxSink.building(TOKENS, new RootFactory()))).isNotNull();
        diagnostics.finish();
    }

    @FuzzTest
    @DisplayName("one valid operation program consumes and diagnoses identically in event and value modes")
    void noneModeMatchesEventsMode(@NotNull final FuzzedDataProvider data) {
        final byte[] program = data.consumeBytes(MAX_PROGRAM_LENGTH);
        final RunResult eventResult = runValidProgram(program, TreeMode.EVENTS);
        final RunResult valueResult = runValidProgram(program, TreeMode.NONE);

        assertThat(valueResult.consumedPositions()).isEqualTo(eventResult.consumedPositions());
        assertThat(valueResult.errors()).isEqualTo(eventResult.errors());
        assertThat(valueResult.diagnostics()).isEqualTo(eventResult.diagnostics());
        assertThat(valueResult.hasErrors()).isEqualTo(eventResult.hasErrors());
        assertThat(eventResult.eventCount()).isPositive();
        assertThat(valueResult.eventCount()).isZero();
    }

    /**
     * Applies one deliberately permissive fuzz operation, including invalid marker reuse.
     *
     * @param parser the active event-mode parser
     * @param operation the unsigned operation byte
     * @param markers ordinary markers opened so far
     * @param completed completed markers produced so far
     */
    private static void applyArbitrary(@NotNull final Parser parser,
            final int operation,
            @NotNull final List<Marker> markers,
            @NotNull final List<CompletedMarker> completed) {
        final int selector = operation >>> 4;
        final int operand = operation & 0x0F;
        switch (selector % 11) {
            case 0 -> markers.add(parser.open());
            case 1 -> {
                if (!markers.isEmpty()) {
                    completed.add(markers.get(operand % markers.size())
                            .complete(TestParsers.kind((operand & 1) == 0 ? ParseKind.EXPR : ParseKind.BINARY)));
                }
            }
            case 2 -> {
                if (!markers.isEmpty()) {
                    markers.get(operand % markers.size()).abandon();
                }
            }
            case 3 -> {
                if (!completed.isEmpty()) {
                    markers.add(completed.get(operand % completed.size()).precede());
                }
            }
            case 4 -> parser.bump();
            case 5 -> parser.bumpRemap(TestParsers.kind((operand & 1) == 0 ? ParseKind.IDENT : ParseKind.NUMBER));
            case 6 -> parser.bumpGlued(TestParsers.kind(ParseKind.SHIFT_RIGHT), 2 + operand % 7);
            case 7 -> parser.eat(TestParsers.kind(tokenDeclaration(operand)));
            case 8 -> parser.requireAdvanced(parser.position() == 0 ? 0 : operand % (parser.position() + 1));
            case 9 -> parser.nth(operand);
            default -> parser.at(TestParsers.kind(tokenDeclaration(operand)));
        }
    }

    /**
     * Runs a structurally valid operation program in one selected tree mode.
     *
     * @param program the bounded operation bytes
     * @param mode the event or value mode
     * @return consumed positions, diagnostics and event count
     */
    @NotNull
    private static RunResult runValidProgram(@NotNull final byte[] program, @NotNull final TreeMode mode) {
        final Diagnostics diagnostics = Diagnostics.create();
        final Parser parser = Parser.create(TOKENS, ParseOptions.forTests().withTreeMode(mode), diagnostics);
        final Marker root = parser.open();
        final List<Integer> consumed = new ArrayList<>();
        for (final byte rawOperation : program) {
            final int operation = Byte.toUnsignedInt(rawOperation);
            final int before = parser.position();
            switch ((operation >>> 5) & 0x07) {
                case 0 -> {
                    if (!parser.atEof()) {
                        parser.bump();
                    }
                }
                case 1 -> parser.eat(TestParsers.kind(ParseKind.IDENT));
                case 2 -> parser.eat(TestParsers.kind(ParseKind.GT));
                case 3 -> parser.nth(operation & 0x0F);
                case 4 -> {
                    final Marker empty = parser.open();
                    empty.complete(TestParsers.kind(ParseKind.EXPR));
                }
                case 5 -> {
                    final Marker child = parser.open();
                    if (!parser.atEof()) {
                        parser.bump();
                    }
                    child.complete(TestParsers.kind(ParseKind.EXPR));
                }
                case 6 -> {
                    final CompletedMarker child = parser.open().complete(TestParsers.kind(ParseKind.EXPR));
                    child.precede().complete(TestParsers.kind(ParseKind.BINARY));
                }
                default -> {
                    if (parser.atGlued(TestParsers.kind(ParseKind.SHIFT_RIGHT),
                            TestParsers.kind(ParseKind.GT), TestParsers.kind(ParseKind.GT))) {
                        parser.bumpGlued(TestParsers.kind(ParseKind.SHIFT_RIGHT), 2);
                    }
                }
            }
            for (int position = before; position < parser.position(); position++) {
                consumed.add(position);
            }
        }
        root.complete(TestParsers.kind(ParseKind.ROOT));
        final ParseEvents events = parser.finish();
        final DiagnosticList retained = diagnostics.finish();
        return new RunResult(List.copyOf(consumed), events.errors(), retained, parser.hasErrors(), events.size());
    }

    @Test
    @DisplayName("the event fuzz oracle rejects parser event invariant failures")
    void rejectsEventInvariantFailures() {
        final Parser parser = Parser.create(TOKENS, ParseOptions.forTests().withTreeMode(TreeMode.EVENTS),
                Diagnostics.create());
        final Marker root = parser.open();
        parser.bump();
        root.complete(TestParsers.kind(ParseKind.ROOT));
        parser.bump();
        final IllegalStateException failure = assertThrows(IllegalStateException.class, parser::finish);

        assertThat(failure).hasMessageStartingWith("parse event invariant E3 failed:");
        assertThatThrownBy(() -> assertAllowed(failure)).isInstanceOf(AssertionError.class)
                .cause().isSameAs(failure);
    }

    /**
     * Rejects any operation failure outside the three documented parser misuse families or parser event invariants.
     *
     * @param failure the caught operation failure
     * @throws AssertionError if the parser did not reject a documented operation misuse
     */
    private static void assertAllowed(@NotNull final RuntimeException failure) {
        if (failure instanceof IllegalStateException && failure.getMessage() != null
                && failure.getMessage().startsWith("parse event invariant ")) {
            throw new AssertionError("parser event invariant failed", failure);
        }
        if (!(failure instanceof GrammarException
                || failure instanceof IllegalStateException
                || failure instanceof IllegalArgumentException)) {
            throw new AssertionError("unexpected parser failure", failure);
        }
    }

    /**
     * Maps a bounded nibble to an ordinary token declaration.
     *
     * @param value the unsigned nibble
     * @return one registered token declaration
     */
    @NotNull
    private static ParseKind tokenDeclaration(final int value) {
        return switch (value % 5) {
            case 0 -> ParseKind.IDENT;
            case 1 -> ParseKind.NUMBER;
            case 2 -> ParseKind.PLUS;
            case 3 -> ParseKind.GT;
            default -> ParseKind.R_PAREN;
        };
    }

    /**
     * Collects raw indices of every significant token, including EOF.
     *
     * @param tokens the fixed token input
     * @return significant raw indices in source order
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
     * Builds 64 real tokens containing trivia and both joint and separated significant pairs.
     *
     * @return the immutable mixed token input
     */
    @NotNull
    private static TokenBuffer createTokens() {
        final List<TestParsers.Piece> pieces = new ArrayList<>(64);
        for (int group = 0; group < 8; group++) {
            pieces.add(TestParsers.piece(ParseKind.IDENT, "a"));
            pieces.add(TestParsers.piece(ParseKind.WHITESPACE, " "));
            pieces.add(TestParsers.piece(ParseKind.NUMBER, "1"));
            pieces.add(TestParsers.piece(ParseKind.COMMENT, "/*c*/"));
            pieces.add(TestParsers.piece(ParseKind.GT, ">"));
            pieces.add(TestParsers.piece(ParseKind.GT, ">"));
            pieces.add(TestParsers.piece(ParseKind.PLUS, "+"));
            pieces.add(TestParsers.piece(ParseKind.WHITESPACE, " "));
        }
        return TestParsers.buffer(pieces.toArray(TestParsers.Piece[]::new));
    }

    /**
     * Captures one mode run's externally observable parse state.
     *
     * @param consumedPositions consumed significant positions in order
     * @param errors parser error entries
     * @param diagnostics retained emitted diagnostics
     * @param hasErrors whether the parser recorded any syntax error
     * @param eventCount finalized compact event count
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record RunResult(@NotNull List<Integer> consumedPositions,
            @NotNull List<SyntaxError> errors,
            @NotNull DiagnosticList diagnostics,
            boolean hasErrors,
            int eventCount) {
    }

    /**
     * Captures the significant raw-token coverage produced by replay.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CoverageSink implements SyntaxSink<List<Integer>> {

        /**
         * Significant raw token indices in callback order.
         */
        @NotNull
        private final List<Integer> indices = new ArrayList<>();

        /**
         * Creates an empty coverage collector.
         */
        private CoverageSink() {
        }

        /**
         * Accepts one structural start without changing token coverage.
         *
         * @param kind the started node kind
         */
        @Override
        public void startNode(@NotNull final SyntaxKind kind) {
        }

        /**
         * Adds every significant raw token represented by one event.
         *
         * @param kind the recorded token kind
         * @param firstIndex the first raw token index
         * @param count the represented significant-token count
         */
        @Override
        public void token(@NotNull final SyntaxKind kind, final int firstIndex, final int count) {
            for (int index = 0; index < count; index++) {
                this.indices.add(firstIndex + index);
            }
        }

        /**
         * Accepts one structural finish without changing token coverage.
         */
        @Override
        public void finishNode() {
        }

        /**
         * Returns an immutable coverage snapshot.
         *
         * @return significant raw token indices in replay order
         */
        @NotNull
        @Override
        public List<Integer> finish() {
            return List.copyOf(this.indices);
        }
    }

    /**
     * Builds token and node callbacks into non-null sentinel objects.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RootFactory implements NodeFactory<Object> {

        /**
         * Creates a stateless root factory.
         */
        private RootFactory() {
        }

        /**
         * Creates one token sentinel.
         *
         * @param tokens the complete token input
         * @param kind the recorded token kind
         * @param firstIndex the first raw token index
         * @param count the represented raw-token count
         * @return a fresh token sentinel
         */
        @NotNull
        @Override
        public Object token(@NotNull final TokenInput tokens, @NotNull final SyntaxKind kind,
                            final int firstIndex, final int count) {
            return new Object();
        }

        /**
         * Creates one node sentinel.
         *
         * @param kind the completed node kind
         * @param children the immutable child values
         * @param start the inclusive source offset
         * @param end the exclusive source offset
         * @return a fresh node sentinel
         */
        @NotNull
        @Override
        public Object node(@NotNull final SyntaxKind kind, @NotNull final List<Object> children,
                           final int start, final int end) {
            return new Object();
        }
    }
}
