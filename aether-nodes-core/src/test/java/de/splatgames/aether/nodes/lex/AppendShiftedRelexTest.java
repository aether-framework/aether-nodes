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

package de.splatgames.aether.nodes.lex;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Differentially verifies a test-side incremental relexer built on shifted token reuse.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AppendShiftedRelexTest {

    @Test
    @DisplayName("insertions in significant and trivia text equal complete lexing")
    void relexesInsertions() {
        assertIncrementalEqualsFull("a+b", "a+bb", 3, 3, 4, TestLexers.SIMPLE);
        assertIncrementalEqualsFull("a + b", "a +  b", 4, 4, 5, TestLexers.SIMPLE);
    }

    @Test
    @DisplayName("deleting part of an identifier equals complete lexing")
    void relexesDeletion() {
        assertIncrementalEqualsFull("aa+b", "a+b", 1, 2, 1, TestLexers.SIMPLE);
    }

    @Test
    @DisplayName("a replacement that merges with the prefix equals complete lexing")
    void relexesMergedPrefix() {
        assertIncrementalEqualsFull("a+b", "ab+b", 1, 1, 2, TestLexers.SIMPLE);
    }

    @Test
    @DisplayName("an inserted newline re-derives line flags on a reused token")
    void relexesLineStructureChange() {
        final RelexResult result = relex(" \n x", " \n\n x", 2, 2, 3, TestLexers.SIMPLE);
        assertEquivalent(result.full(), result.incremental());
        final int x = result.incremental().indexAt(4);

        assertThat(result.incremental().flags(x))
                .isEqualTo(TokenFlags.PRECEDED_BY_NEWLINE | TokenFlags.AT_LINE_START
                        | TokenFlags.JOINT_WITH_NEXT);
    }

    @Test
    @DisplayName("a seam between carriage return and line feed equals complete lexing")
    void relexesCrLfSeam() {
        assertIncrementalEqualsFull("a\nx", "a\r\nx", 1, 1, 2, new SplitNewlineLexer());
    }

    @Test
    @DisplayName("virtual tokens sharing a start are replaced together without duplication")
    void relexesVirtualTokenRun() {
        assertIncrementalEqualsFull("abc", "abbc", 2, 2, 3, TestLexers.VIRTUALS);
    }

    @Test
    @DisplayName("a restartable non-base mode state resumes and reuses the suffix")
    void relexesFromNestedModes() {
        assertIncrementalEqualsFull("{ab}x", "{abb}x", 3, 3, 4, new RestartableModesLexer());
    }

    @Test
    @DisplayName("diagnostics attached to the reused tail shift with their tokens")
    void relexesDiagnosticTail() {
        final Lexer diagnostics = cx -> {
            cx.advance();
            cx.error(LexCodes.MALFORMED_NUMBER, Message.text("per token"));
            return TestLexers.kind(LexKind.IDENT);
        };

        assertIncrementalEqualsFull("abcde", "abbcde", 2, 2, 3, diagnostics);
    }

    @Test
    @DisplayName("an introduced unterminated construct relexes through EOF without resynchronizing")
    void relexesUnterminatedConstructToEnd() {
        assertIncrementalEqualsFull("a+b", "a+\"b", 2, 2, 3, new UnterminatedStringLexer());
    }

    @Test
    @DisplayName("astral source text moves by UTF-16 offsets without splitting the copied token")
    void shiftsAstralTailByCodeUnits() {
        assertIncrementalEqualsFull("a+😀", "a++😀", 2, 2, 3, TestLexers.SIMPLE);
    }

    @Test
    @DisplayName("tail reuse invokes the lexer three times while a complete lex invokes it seventeen times")
    void avoidsScanningTheUnchangedTail() {
        final String oldText = "a + b + c + d + e";
        final String newText = "a + bb + c + d + e";
        final SourceMap sources = SourceMap.create();
        final SourceUnit oldUnit = sources.addRoot(SourceText.of("old.expr", oldText));
        final SourceUnit newUnit = sources.addRoot(SourceText.of("new.expr", newText));
        final ModeStack base = TestLexers.baseModes();
        final ModeTable modes = ModeTable.create(base);
        final LexOptions options = options(base, modes);
        final TokenBuffer old = Tokenizer.tokenize(
                oldUnit, LexKind.KINDS.vocabulary(), TestLexers.SIMPLE, options);
        final CountingLexer incrementalLexer = new CountingLexer();

        final TokenBuffer incremental = incrementalRelex(
                old, newUnit, 5, 5, 6, incrementalLexer, options);
        final int incrementalCalls = incrementalLexer.calls();
        final CountingLexer fullLexer = new CountingLexer();
        final TokenBuffer full = Tokenizer.tokenize(
                newUnit, LexKind.KINDS.vocabulary(), fullLexer, options);

        assertAll(
                () -> assertEquivalent(full, incremental),
                () -> assertThat(incrementalCalls).isEqualTo(3),
                () -> assertThat(fullLexer.calls()).isEqualTo(17));
    }

    /**
     * Builds both paths for one textual edit.
     *
     * @param oldText text before the edit
     * @param newText text after the edit
     * @param editStart shared edit start
     * @param oldEditEnd exclusive old edit end
     * @param newEditEnd exclusive new edit end
     * @param lexer stateless scanner used by both paths
     * @return the full and incremental results
     */
    @NotNull
    private static RelexResult relex(@NotNull final String oldText, @NotNull final String newText,
                                     final int editStart, final int oldEditEnd, final int newEditEnd,
                                     @NotNull final Lexer lexer) {
        final SourceMap sources = SourceMap.create();
        final SourceUnit oldUnit = sources.addRoot(SourceText.of("old.expr", oldText));
        final SourceUnit newUnit = sources.addRoot(SourceText.of("new.expr", newText));
        final ModeStack base = TestLexers.baseModes();
        final ModeTable modes = ModeTable.create(base);
        final LexOptions options = options(base, modes);
        final TokenBuffer old = Tokenizer.tokenize(oldUnit, LexKind.KINDS.vocabulary(), lexer, options);
        final TokenBuffer incremental = incrementalRelex(
                old, newUnit, editStart, oldEditEnd, newEditEnd, lexer, options);
        final TokenBuffer full = Tokenizer.tokenize(newUnit, LexKind.KINDS.vocabulary(), lexer, options);
        return new RelexResult(full, incremental);
    }

    /**
     * Compares one test-side incremental result with complete tokenization.
     *
     * @param oldText text before the edit
     * @param newText text after the edit
     * @param editStart shared edit start
     * @param oldEditEnd exclusive old edit end
     * @param newEditEnd exclusive new edit end
     * @param lexer stateless scanner used by both paths
     */
    private static void assertIncrementalEqualsFull(@NotNull final String oldText, @NotNull final String newText,
                                                     final int editStart, final int oldEditEnd,
                                                     final int newEditEnd, @NotNull final Lexer lexer) {
        final RelexResult result = relex(oldText, newText, editStart, oldEditEnd, newEditEnd, lexer);
        assertEquivalent(result.full(), result.incremental());
    }

    /**
     * Implements restart selection, streaming resynchronization and shifted tail reuse for the test oracle.
     *
     * @param old immutable tokenization before the edit
     * @param newUnit source unit after the edit
     * @param editStart shared edit start
     * @param oldEditEnd exclusive old edit end
     * @param newEditEnd exclusive new edit end
     * @param lexer stateless scanner
     * @param options state and lookahead recording options
     * @return the incrementally relexed buffer
     */
    @NotNull
    @SuppressWarnings("CheckReturnValue")
    private static TokenBuffer incrementalRelex(@NotNull final TokenBuffer old, @NotNull final SourceUnit newUnit,
                                                 final int editStart, final int oldEditEnd, final int newEditEnd,
                                                 @NotNull final Lexer lexer, @NotNull final LexOptions options) {
        int restartIndex = 0;
        while (restartIndex < old.size() - 1 && old.lookaheadEnd(restartIndex) < editStart) {
            restartIndex++;
        }
        final ModeTable modes = old.modeTable();
        if (modes == null) {
            throw new IllegalStateException("test relexer requires recorded states");
        }
        while (restartIndex > 0 && !isRestartable(old.state(restartIndex), modes, lexer)) {
            restartIndex--;
        }
        final int restartOffset = old.start(restartIndex);
        while (restartIndex > 0 && old.start(restartIndex - 1) == restartOffset) {
            restartIndex--;
        }
        final int restartState = old.state(restartIndex);
        final ModeStack restartModes = restartState == ModeTable.UNINTERNED
                ? options.initialModes() : modes.stack(restartState);
        final int delta = newEditEnd - oldEditEnd;
        final TokenBuffer.Builder builder = TokenBuffer.builder(
                newUnit, old.vocabulary(), old.startOffset())
                .recordStates(modes)
                .recordLookahead()
                .appendShifted(old, 0, restartIndex, 0);
        final LexOptions suffixOptions = options
                .withRange(restartOffset, newUnit.text().length())
                .withInitialModes(restartModes);
        final TokenStream stream = Tokenizer.stream(newUnit, old.vocabulary(), lexer, suffixOptions);
        int candidate = restartIndex;
        while (stream.advance()) {
            if (stream.kind().isEof()) {
                for (final Diagnostic diagnostic : stream.diagnostics()) {
                    builder.eofDiagnostic(diagnostic);
                }
                return builder.build(newUnit.text().length());
            }
            final int oldStart = stream.start() - delta;
            while (candidate < old.size() && old.start(candidate) < oldStart) {
                candidate++;
            }
            if (stream.start() >= newEditEnd
                    && candidate < old.size()
                    && old.start(candidate) == oldStart
                    && old.start(candidate) >= oldEditEnd
                    && old.state(candidate) == stream.state()) {
                return builder.appendShifted(old, candidate, old.size(), delta)
                        .build(newUnit.text().length());
            }
            builder.add(stream.kind(), stream.start(), stream.flags(), stream.state(), stream.lookaheadEnd());
            for (final Diagnostic diagnostic : stream.diagnostics()) {
                builder.diagnostic(diagnostic);
            }
        }
        throw new IllegalStateException("test token stream ended without EOF");
    }

    /**
     * Tests one stored state for restartability.
     *
     * @param state stored state id or the uninterned sentinel
     * @param modes table that interprets state ids
     * @param lexer scanner that decides legal restart stacks
     * @return {@code true} when the state is interned and restartable
     */
    private static boolean isRestartable(final int state, @NotNull final ModeTable modes,
                                         @NotNull final Lexer lexer) {
        return state != ModeTable.UNINTERNED && lexer.isRestartable(modes.stack(state));
    }

    /**
     * Creates options that record every column required by incremental selection.
     *
     * @param base initial mode stack
     * @param modes shared state interning table
     * @return immutable lexer options
     */
    @NotNull
    private static LexOptions options(@NotNull final ModeStack base, @NotNull final ModeTable modes) {
        return LexOptions.defaults().withInitialModes(base).withStates(modes).withLookahead(true);
    }

    /**
     * Compares every buffer column used by incremental lexing.
     *
     * @param expected complete tokenization
     * @param actual incremental tokenization
     */
    private static void assertEquivalent(@NotNull final TokenBuffer expected, @NotNull final TokenBuffer actual) {
        assertAll(
                () -> assertThat(actual.dump()).isEqualTo(expected.dump()),
                () -> assertThat(actual.diagnostics()).isEqualTo(expected.diagnostics()),
                () -> assertThat(actual.size()).isEqualTo(expected.size()));
        for (int index = 0; index < expected.size(); index++) {
            final int current = index;
            assertAll(
                    () -> assertThat(actual.state(current)).isEqualTo(expected.state(current)),
                    () -> assertThat(actual.lookaheadEnd(current)).isEqualTo(expected.lookaheadEnd(current)));
        }
    }

    /**
     * Holds the two buffers compared by one edit scenario.
     *
     * @param full complete tokenization
     * @param incremental shifted-reuse tokenization
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record RelexResult(@NotNull TokenBuffer full, @NotNull TokenBuffer incremental) {
    }

    /**
     * Counts ordinary lexer callbacks while delegating to the simple fixture lexer.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CountingLexer implements Lexer {

        /**
         * Number of ordinary callbacks observed.
         */
        @NotNull
        private final AtomicInteger calls = new AtomicInteger();

        /**
         * Counts and delegates one token scan.
         *
         * @param cx active lexer context
         * @return the simple lexer's token kind
         */
        @NotNull
        @Override
        public SyntaxKind next(@NotNull final LexContext cx) {
            this.calls.incrementAndGet();
            return TestLexers.SIMPLE.next(cx);
        }

        /**
         * Returns the number of ordinary callbacks observed.
         *
         * @return callback count
         */
        int calls() {
            return this.calls.get();
        }
    }

    /**
     * Delegates mode scanning while accepting every valid mode stack as a restart point.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RestartableModesLexer implements Lexer {

        /**
         * Delegates one mode-aware scan.
         *
         * @param cx active lexer context
         * @return the mode fixture's token kind
         */
        @NotNull
        @Override
        public SyntaxKind next(@NotNull final LexContext cx) {
            return TestLexers.MODES.next(cx);
        }

        /**
         * Accepts every immutable stack represented by the mode table.
         *
         * @param modes candidate stack
         * @return always {@code true}
         */
        @Override
        public boolean isRestartable(@NotNull final ModeStack modes) {
            return true;
        }
    }

    /**
     * Recognizes a quote-delimited tail and reports an unterminated string at EOF.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class UnterminatedStringLexer implements Lexer {

        /**
         * Scans one string or delegates one ordinary token.
         *
         * @param cx active lexer context
         * @return string or simple token kind
         */
        @NotNull
        @Override
        public SyntaxKind next(@NotNull final LexContext cx) {
            if (cx.peek() != '"') {
                return TestLexers.SIMPLE.next(cx);
            }
            cx.advance();
            while (cx.peek() >= 0 && cx.peek() != '"') {
                cx.advanceCodePoint();
            }
            if (!cx.eat('"')) {
                cx.flag(TokenFlags.UNTERMINATED);
                cx.error(LexCodes.UNTERMINATED, Message.text("unterminated string"));
            }
            return TestLexers.kind(LexKind.STRING);
        }
    }

    /**
     * Emits carriage return and line feed as separate trivia tokens for seam testing.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SplitNewlineLexer implements Lexer {

        /**
         * Scans one source code point without joining a CRLF pair.
         *
         * @param cx active lexer context
         * @return newline or identifier kind
         */
        @NotNull
        @Override
        public SyntaxKind next(@NotNull final LexContext cx) {
            final int current = cx.advanceCodePoint();
            return current == '\r' || current == '\n'
                    ? TestLexers.kind(LexKind.NEWLINE)
                    : TestLexers.kind(LexKind.IDENT);
        }
    }
}
