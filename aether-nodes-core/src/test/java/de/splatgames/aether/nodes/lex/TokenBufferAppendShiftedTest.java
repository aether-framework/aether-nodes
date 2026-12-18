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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies shifted token-range copying, metadata validation, failure atomicity and cancellation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenBufferAppendShiftedTest {

    @Test
    @DisplayName("copying a complete buffer reproduces every stored column and diagnostic identity")
    void copiesCompleteBuffer() {
        final SourceUnit unit = TestLexers.unit("a+b");
        final ModeTable modes = ModeTable.create(TestLexers.baseModes());
        final Diagnostic tokenDiagnostic = diagnostic(unit.span(0, 1), "token");
        final Diagnostic eofDiagnostic = diagnostic(unit.span(3, 3), "finish");
        final TokenBuffer.Builder sourceBuilder = TokenBuffer.builder(unit, LexKind.KINDS.vocabulary())
                .recordStates(modes)
                .recordLookahead()
                .add(kind(LexKind.IDENT), 0, TokenFlags.USER_1, 0, 2)
                .diagnostic(tokenDiagnostic)
                .add(kind(LexKind.PLUS), 1, 0, ModeTable.UNINTERNED, 2)
                .add(kind(LexKind.IDENT), 2, TokenFlags.MALFORMED, 0, 4);
        sourceBuilder.eofDiagnostic(eofDiagnostic);
        final TokenBuffer source = sourceBuilder.build(3);

        final TokenBuffer copied = TokenBuffer.builder(unit, LexKind.KINDS.vocabulary())
                .recordStates(modes)
                .recordLookahead()
                .appendShifted(source, 0, source.size(), 0)
                .build(3);

        assertAll(
                () -> assertThat(copied.dump()).isEqualTo(source.dump()),
                () -> assertThat(copied.hasStates()).isTrue(),
                () -> assertThat(copied.hasLookahead()).isTrue(),
                () -> assertThat(copied.diagnostics()).containsExactly(tokenDiagnostic, eofDiagnostic),
                () -> assertThat(copied.diagnostics().get(0)).isSameAs(tokenDiagnostic),
                () -> assertThat(copied.diagnostics().get(1)).isSameAs(eofDiagnostic));
        for (int index = 0; index < source.size(); index++) {
            final int current = index;
            assertAll(
                    () -> assertThat(copied.state(current)).isEqualTo(source.state(current)),
                    () -> assertThat(copied.lookaheadEnd(current)).isEqualTo(source.lookaheadEnd(current)));
        }
    }

    @Test
    @DisplayName("a copied tail behind a relexed prefix equals a full lex and derives new adjacency flags")
    void copiesTailBehindPrefix() {
        final TokenBuffer source = Tokenizer.tokenize(
                TestLexers.unit("a+b"), LexKind.KINDS.vocabulary(), TestLexers.SIMPLE);
        final SourceUnit edited = TestLexers.unit("1 a+b");
        final TokenBuffer copied = TokenBuffer.builder(edited, LexKind.KINDS.vocabulary())
                .add(kind(LexKind.NUMBER), 0, 0)
                .add(kind(LexKind.WHITESPACE), 1, 0)
                .appendShifted(source, 0, source.size(), 2)
                .build(5);
        final TokenBuffer full = Tokenizer.tokenize(edited, LexKind.KINDS.vocabulary(), TestLexers.SIMPLE);

        assertAll(
                () -> assertThat(copied.dump()).isEqualTo("""
                        NUMBER@0..1 "1" [AT_LINE_START]
                        WHITESPACE@1..2 " "
                        IDENT@2..3 "a" [JOINT_WITH_NEXT]
                        PLUS@3..4 "+" [JOINT_WITH_NEXT]
                        IDENT@4..5 "b" [JOINT_WITH_NEXT]
                        EOF@5..5 ""
                        """),
                () -> assertThat(copied.dump()).isEqualTo(full.dump()),
                () -> assertThat(source.flags(0))
                        .isEqualTo(TokenFlags.JOINT_WITH_NEXT | TokenFlags.AT_LINE_START),
                () -> assertThat(copied.flags(2)).isEqualTo(TokenFlags.JOINT_WITH_NEXT));
    }

    @Test
    @DisplayName("lexer-settable flags survive while derived flags are recomputed")
    void preservesLexerFlagsOnly() {
        final SourceUnit sourceUnit = TestLexers.unit("a");
        final int lexerFlags = TokenFlags.UNTERMINATED | TokenFlags.MALFORMED
                | TokenFlags.USER_1 | TokenFlags.USER_2;
        final TokenBuffer source = TokenBuffer.builder(sourceUnit, LexKind.KINDS.vocabulary())
                .add(kind(LexKind.IDENT), 0, lexerFlags)
                .build(1);
        final SourceUnit destination = TestLexers.unit(" a");

        final TokenBuffer copied = TokenBuffer.builder(destination, LexKind.KINDS.vocabulary())
                .add(kind(LexKind.WHITESPACE), 0, 0)
                .appendShifted(source, 0, source.size(), 1)
                .build(2);

        assertThat(copied.flags(1)).isEqualTo(
                lexerFlags | TokenFlags.JOINT_WITH_NEXT | TokenFlags.AT_LINE_START);
    }

    @Test
    @DisplayName("selecting the source EOF drops its token and transfers its diagnostics last")
    void transfersEofDiagnosticsWithoutCopyingEof() {
        final Diagnostic first = Diagnostic.builder(Severity.ERROR, Message.text("first")).build();
        final Diagnostic second = Diagnostic.builder(Severity.WARNING, Message.text("second")).build();
        final Diagnostic caller = Diagnostic.builder(Severity.INFO, Message.text("caller")).build();
        final TokenBuffer.Builder sourceBuilder = TokenBuffer.builder(
                TestLexers.unit(""), LexKind.KINDS.vocabulary());
        sourceBuilder.eofDiagnostic(first);
        sourceBuilder.eofDiagnostic(second);
        final TokenBuffer source = sourceBuilder.build(0);
        final TokenBuffer.Builder destination = TokenBuffer.builder(
                TestLexers.unit("a"), LexKind.KINDS.vocabulary());

        final TokenBuffer result = destination
                .appendShifted(source, 0, source.size(), 0)
                .add(kind(LexKind.IDENT), 0, 0)
                .diagnostic(caller)
                .build(1);

        assertAll(
                () -> assertThat(result.size()).isEqualTo(2),
                () -> assertThat(result.kind(result.size() - 1)).isSameAs(kind(LexKind.EOF)),
                () -> assertThat(result.diagnostics(result.size() - 1)).containsExactly(first, second),
                () -> assertThat(result.diagnostics()).containsExactly(caller, first, second));
    }

    @Test
    @DisplayName("an empty range at EOF transfers nothing and still polls cancellation once")
    void treatsEmptyEofRangeAsNoOp() {
        final Diagnostic finish = Diagnostic.builder(Severity.ERROR, Message.text("finish")).build();
        final TokenBuffer.Builder sourceBuilder = TokenBuffer.builder(
                TestLexers.unit(""), LexKind.KINDS.vocabulary());
        sourceBuilder.eofDiagnostic(finish);
        final TokenBuffer source = sourceBuilder.build(0);
        final AtomicInteger checks = new AtomicInteger();
        final TokenBuffer.Builder destination = TokenBuffer.builder(
                TestLexers.unit(""), LexKind.KINDS.vocabulary());

        final TokenBuffer result = destination
                .appendShifted(source, source.size(), source.size(), 0,
                        () -> checks.incrementAndGet() < 0)
                .build(0);

        assertAll(
                () -> assertThat(result.diagnostics()).isEmpty(),
                () -> assertThat(result.size()).isEqualTo(1),
                () -> assertThat(checks).hasValue(1));
    }

    @Test
    @DisplayName("diagnostics follow selected token owners and diagnostics outside the range are omitted")
    void copiesOnlySelectedTokenDiagnostics() {
        final SourceUnit sourceUnit = TestLexers.unit("abcd");
        final Diagnostic before = diagnostic(sourceUnit.span(0, 1), "before");
        final Diagnostic first = diagnostic(sourceUnit.span(1, 2), "first");
        final Diagnostic last = diagnostic(sourceUnit.span(3, 4), "last");
        final TokenBuffer source = TokenBuffer.builder(sourceUnit, LexKind.KINDS.vocabulary())
                .add(kind(LexKind.IDENT), 0, 0)
                .diagnostic(before)
                .add(kind(LexKind.IDENT), 1, 0)
                .diagnostic(first)
                .add(kind(LexKind.IDENT), 2, 0)
                .add(kind(LexKind.IDENT), 3, 0)
                .diagnostic(last)
                .build(4);
        final SourceUnit destination = TestLexers.unit("xxxabc");

        final TokenBuffer result = TokenBuffer.builder(destination, LexKind.KINDS.vocabulary(), 3)
                .appendShifted(source, 1, 4, 2)
                .build(6);
        final Diagnostic expectedFirst = diagnostic(destination.span(3, 4), "first");
        final Diagnostic expectedLast = diagnostic(destination.span(5, 6), "last");

        assertAll(
                () -> assertThat(result.diagnostics()).hasSize(2),
                () -> assertThat(result.diagnostics(0)).containsExactly(expectedFirst),
                () -> assertThat(result.diagnostics(1)).isEmpty(),
                () -> assertThat(result.diagnostics(2)).containsExactly(expectedLast),
                () -> assertThat(result.diagnostics()).doesNotContain(before));
    }

    @Test
    @DisplayName("diagnostics on tokens beyond the selected upper bound are omitted")
    void omitsDiagnosticsPastSelectedUpperBound() {
        final SourceUnit sourceUnit = TestLexers.unit("abcd");
        final Diagnostic selected = diagnostic(sourceUnit.span(0, 1), "selected");
        final Diagnostic afterRange = diagnostic(sourceUnit.span(2, 3), "after range");
        final TokenBuffer source = TokenBuffer.builder(sourceUnit, LexKind.KINDS.vocabulary())
                .add(kind(LexKind.IDENT), 0, 0)
                .diagnostic(selected)
                .add(kind(LexKind.IDENT), 1, 0)
                .add(kind(LexKind.IDENT), 2, 0)
                .diagnostic(afterRange)
                .add(kind(LexKind.IDENT), 3, 0)
                .build(4);
        final SourceUnit destination = TestLexers.unit("xxabcd");

        final TokenBuffer result = TokenBuffer.builder(destination, LexKind.KINDS.vocabulary(), 2)
                .appendShifted(source, 0, 2, 2)
                .build(4);
        final Diagnostic expected = diagnostic(destination.span(2, 3), "selected");

        assertAll(
                () -> assertThat(result.diagnostics()).containsExactly(expected),
                () -> assertThat(result.diagnostics(0)).containsExactly(expected),
                () -> assertThat(result.diagnostics(1)).isEmpty(),
                () -> assertThat(result.diagnostics(result.size() - 1)).isEmpty());
    }

    @Test
    @DisplayName("diagnostic spans move to the destination unit while third-unit spans stay fixed")
    void reanchorsDiagnosticSpans() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit sourceUnit = sources.addRoot(SourceText.of("old.expr", "ab"));
        final SourceUnit destination = sources.addRoot(SourceText.of("new.expr", "xxxab"));
        final SourceUnit third = sources.addRoot(SourceText.of("included.expr", "z"));
        final Label moved = Label.primary(sourceUnit.span(0, 1), "moved");
        final Label unchanged = Label.secondary(third.span(0, 1), "included");
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("problem"))
                .label(moved)
                .label(unchanged)
                .build();
        final TokenBuffer source = TokenBuffer.builder(sourceUnit, LexKind.KINDS.vocabulary())
                .add(kind(LexKind.IDENT), 0, 0)
                .diagnostic(diagnostic)
                .add(kind(LexKind.IDENT), 1, 0)
                .build(2);

        final TokenBuffer result = TokenBuffer.builder(destination, LexKind.KINDS.vocabulary(), 3)
                .appendShifted(source, 0, source.size(), 3)
                .build(5);
        final Diagnostic shifted = result.diagnostics(0).getFirst();

        assertAll(
                () -> assertThat(shifted).isNotSameAs(diagnostic),
                () -> assertThat(shifted.labels().get(0).span()).isEqualTo(destination.span(3, 4)),
                () -> assertThat(shifted.labels().get(1)).isSameAs(unchanged));
    }

    @Test
    @DisplayName("zero delta still retargets spans when source-unit ids differ")
    void retargetsDiagnosticSpansAtZeroDelta() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit sourceUnit = sources.addRoot(SourceText.of("old.expr", "a"));
        final SourceUnit destination = sources.addRoot(SourceText.of("new.expr", "a"));
        final Diagnostic diagnostic = diagnostic(sourceUnit.span(0, 1), "problem");
        final TokenBuffer source = TokenBuffer.builder(sourceUnit, LexKind.KINDS.vocabulary())
                .add(kind(LexKind.IDENT), 0, 0)
                .diagnostic(diagnostic)
                .build(1);

        final Diagnostic shifted = TokenBuffer.builder(destination, LexKind.KINDS.vocabulary())
                .appendShifted(source, 0, source.size(), 0)
                .build(1)
                .diagnostics(0)
                .getFirst();

        assertThat(shifted.labels().getFirst().span()).isEqualTo(destination.span(0, 1));
    }

    @Test
    @DisplayName("zero delta and one unit id retain diagnostic identity")
    void retainsDiagnosticIdentityWithoutShift() {
        final SourceUnit unit = TestLexers.unit("a");
        final Diagnostic diagnostic = diagnostic(unit.span(0, 1), "problem");
        final TokenBuffer source = TokenBuffer.builder(unit, LexKind.KINDS.vocabulary())
                .add(kind(LexKind.IDENT), 0, 0)
                .diagnostic(diagnostic)
                .build(1);

        final Diagnostic copied = TokenBuffer.builder(unit, LexKind.KINDS.vocabulary())
                .appendShifted(source, 0, source.size(), 0)
                .build(1)
                .diagnostics(0)
                .getFirst();

        assertThat(copied).isSameAs(diagnostic);
    }

    @Test
    @DisplayName("null source and cancellation arguments are rejected by parameter name")
    void rejectsNullArguments() {
        final TokenBuffer source = simple("a");
        final TokenBuffer.Builder builder = TokenBuffer.builder(
                TestLexers.unit("a"), LexKind.KINDS.vocabulary());

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> builder.appendShifted(null, 0, 0, 0))
                        .withMessage("source"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> builder.appendShifted(source, 0, 1, 0, null))
                        .withMessage("cancellation"));
    }

    @Test
    @DisplayName("invalid source token ranges are rejected")
    void rejectsInvalidRanges() {
        final TokenBuffer source = simple("a");

        assertAll(
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> TokenBuffer.builder(
                        source.unit(), LexKind.KINDS.vocabulary()).appendShifted(source, -1, 0, 0)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> TokenBuffer.builder(
                        source.unit(), LexKind.KINDS.vocabulary())
                        .appendShifted(source, 0, source.size() + 1, 0)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> TokenBuffer.builder(
                        source.unit(), LexKind.KINDS.vocabulary()).appendShifted(source, 2, 1, 0)));
    }

    @Test
    @DisplayName("a different kind registry is rejected before copying")
    void rejectsRegistryMismatch() {
        final SourceUnit unit = TestLexers.unit("a");
        final TokenBuffer source = TokenBuffer.builder(unit, TestLexers.ForeignKind.KINDS.vocabulary())
                .add(TestLexers.ForeignKind.KINDS.kind(TestLexers.ForeignKind.TOKEN), 0, 0)
                .build(1);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> TokenBuffer.builder(unit, LexKind.KINDS.vocabulary())
                        .appendShifted(source, 0, source.size(), 0))
                .withMessageContaining("kind registry mismatch");
    }

    @Test
    @DisplayName("state recording must match in both directions")
    void rejectsStateRecordingMismatch() {
        final SourceUnit unit = TestLexers.unit("a");
        final ModeTable modes = ModeTable.create(TestLexers.baseModes());
        final TokenBuffer withoutStates = simple("a");
        final TokenBuffer withStates = TokenBuffer.builder(unit, LexKind.KINDS.vocabulary())
                .recordStates(modes)
                .add(kind(LexKind.IDENT), 0, 0, 0, -1)
                .build(1);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> TokenBuffer.builder(unit, LexKind.KINDS.vocabulary())
                                .appendShifted(withStates, 0, 0, 0))
                        .withMessage("state recording mismatch: source=true, builder=false"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> TokenBuffer.builder(unit, LexKind.KINDS.vocabulary())
                                .recordStates(modes)
                                .appendShifted(withoutStates, 0, 0, 0))
                        .withMessage("state recording mismatch: source=false, builder=true"));
    }

    @Test
    @DisplayName("recorded state ids require the identical mode table")
    void rejectsDifferentModeTable() {
        final SourceUnit unit = TestLexers.unit("a");
        final ModeTable sourceModes = ModeTable.create(TestLexers.baseModes());
        final ModeTable destinationModes = ModeTable.create(TestLexers.baseModes());
        final TokenBuffer source = TokenBuffer.builder(unit, LexKind.KINDS.vocabulary())
                .recordStates(sourceModes)
                .add(kind(LexKind.IDENT), 0, 0, 0, -1)
                .build(1);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> TokenBuffer.builder(unit, LexKind.KINDS.vocabulary())
                        .recordStates(destinationModes)
                        .appendShifted(source, 0, 0, 0))
                .withMessageContaining("state table mismatch");
    }

    @Test
    @DisplayName("lookahead recording must match in both directions")
    void rejectsLookaheadRecordingMismatch() {
        final SourceUnit unit = TestLexers.unit("a");
        final TokenBuffer withoutLookahead = simple("a");
        final TokenBuffer withLookahead = TokenBuffer.builder(unit, LexKind.KINDS.vocabulary())
                .recordLookahead()
                .add(kind(LexKind.IDENT), 0, 0, ModeTable.UNINTERNED, 1)
                .build(1);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> TokenBuffer.builder(unit, LexKind.KINDS.vocabulary())
                                .appendShifted(withLookahead, 0, 0, 0))
                        .withMessage("lookahead recording mismatch: source=true, builder=false"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> TokenBuffer.builder(unit, LexKind.KINDS.vocabulary())
                                .recordLookahead()
                                .appendShifted(withoutLookahead, 0, 0, 0))
                        .withMessage("lookahead recording mismatch: source=false, builder=true"));
    }

    @Test
    @DisplayName("a shifted start below zero is rejected without changing the builder")
    void rejectsNegativeShiftedStartAtomically() {
        final SourceUnit sourceUnit = TestLexers.unit("xxa");
        final TokenBuffer source = TokenBuffer.builder(sourceUnit, LexKind.KINDS.vocabulary(), 2)
                .add(kind(LexKind.IDENT), 2, 0)
                .build(3);
        final SourceUnit destination = TestLexers.unit("z");
        final TokenBuffer.Builder builder = TokenBuffer.builder(destination, LexKind.KINDS.vocabulary())
                .add(kind(LexKind.IDENT), 0, 0);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> builder.appendShifted(source, 0, 1, -3))
                .withMessage("shifting start 2 by -3 yields a negative offset");
        assertThat(builder.build(1).dump()).isEqualTo("""
                IDENT@0..1 "z" [JOINT_WITH_NEXT,AT_LINE_START]
                EOF@1..1 ""
                """);
    }

    @Test
    @DisplayName("a source end shifted beyond the integer range is rejected")
    void rejectsOffsetOverflow() {
        final TokenBuffer source = simple("a");

        assertThatIllegalArgumentException()
                .isThrownBy(() -> TokenBuffer.builder(source.unit(), LexKind.KINDS.vocabulary())
                        .appendShifted(source, 0, 1, Integer.MAX_VALUE - 1))
                .withMessageContaining("shifting source range end 1")
                .withMessageContaining("overflows the offset range");
    }

    @Test
    @DisplayName("a diagnostic shifted below zero is rejected before any token is copied")
    void rejectsInvalidDiagnosticShiftAtomically() {
        final SourceUnit sourceUnit = TestLexers.unit("xxxxxa");
        final Diagnostic diagnostic = diagnostic(sourceUnit.span(0, 1), "before token");
        final TokenBuffer source = TokenBuffer.builder(sourceUnit, LexKind.KINDS.vocabulary(), 5)
                .add(kind(LexKind.IDENT), 5, 0)
                .diagnostic(diagnostic)
                .build(6);
        final TokenBuffer.Builder destination = TokenBuffer.builder(
                TestLexers.unit("a"), LexKind.KINDS.vocabulary());

        assertThatIllegalArgumentException()
                .isThrownBy(() -> destination.appendShifted(source, 0, 1, -5))
                .withMessage("shifting diagnostic span #0:0..1 by -5 leaves the offset range");
        final TokenBuffer unchanged = destination.build(0);
        assertAll(
                () -> assertThat(unchanged.size()).isEqualTo(1),
                () -> assertThat(unchanged.hasDiagnostics()).isFalse());
    }

    @Test
    @DisplayName("a consumed builder rejects shifted appends")
    void rejectsAppendAfterBuild() {
        final TokenBuffer source = simple("a");
        final TokenBuffer.Builder builder = TokenBuffer.builder(source.unit(), LexKind.KINDS.vocabulary());
        final TokenBuffer built = builder.build(0);
        assertThat(built.size()).isEqualTo(1);

        assertThatIllegalStateException()
                .isThrownBy(() -> builder.appendShifted(source, 0, 0, 0))
                .withMessage("token buffer builder was already built");
    }

    @Test
    @DisplayName("a non-empty shifted append prevents later metadata configuration")
    void preventsRecordingConfigurationAfterCopy() {
        final TokenBuffer source = simple("a");
        final ModeTable modes = ModeTable.create(TestLexers.baseModes());
        final TokenBuffer.Builder builder = TokenBuffer.builder(source.unit(), LexKind.KINDS.vocabulary())
                .appendShifted(source, 0, 1, 0);

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.recordStates(modes))
                        .withMessage("mode states must be enabled before the first token"),
                () -> assertThatIllegalStateException().isThrownBy(builder::recordLookahead)
                        .withMessage("lookahead extents must be enabled before the first token"));
    }

    @Test
    @DisplayName("an empty shifted append still permits metadata configuration")
    void permitsRecordingConfigurationAfterEmptyCopy() {
        final TokenBuffer source = simple("a");
        final ModeTable modes = ModeTable.create(TestLexers.baseModes());
        final TokenBuffer.Builder builder = TokenBuffer.builder(source.unit(), LexKind.KINDS.vocabulary())
                .appendShifted(source, 0, 0, 0);

        final TokenBuffer result = builder.recordStates(modes).recordLookahead().build(0);

        assertAll(
                () -> assertThat(result.hasStates()).isTrue(),
                () -> assertThat(result.hasLookahead()).isTrue());
    }

    @Test
    @DisplayName("states and lookahead ends copy exactly while offset extents shift")
    void copiesStatesAndShiftsLookahead() {
        final SourceUnit sourceUnit = TestLexers.unit("ab");
        final ModeTable modes = ModeTable.create(TestLexers.baseModes());
        final TokenBuffer source = TokenBuffer.builder(sourceUnit, LexKind.KINDS.vocabulary())
                .recordStates(modes)
                .recordLookahead()
                .add(kind(LexKind.IDENT), 0, 0, 0, 3)
                .add(kind(LexKind.IDENT), 1, 0, ModeTable.UNINTERNED, 2)
                .build(2);
        final SourceUnit destination = TestLexers.unit("xxab");

        final TokenBuffer result = TokenBuffer.builder(destination, LexKind.KINDS.vocabulary(), 2)
                .recordStates(modes)
                .recordLookahead()
                .appendShifted(source, 0, source.size(), 2)
                .build(4);

        assertAll(
                () -> assertThat(result.state(0)).isZero(),
                () -> assertThat(result.state(1)).isEqualTo(ModeTable.UNINTERNED),
                () -> assertThat(result.lookaheadEnd(0)).isEqualTo(5),
                () -> assertThat(result.lookaheadEnd(1)).isEqualTo(4),
                () -> assertThat(result.lookaheadEnd(2)).isEqualTo(4));
    }

    @Test
    @DisplayName("shifted copying reads token text from the destination only")
    void doesNotReadOrCompareSourceText() {
        final TokenBuffer source = simple("a+b");
        final SourceUnit destination = TestLexers.unit("xyz");

        final TokenBuffer result = TokenBuffer.builder(destination, LexKind.KINDS.vocabulary())
                .appendShifted(source, 0, source.size(), 0)
                .build(3);

        assertAll(
                () -> assertThat(result.text(0)).isEqualTo("x"),
                () -> assertThat(result.text(1)).isEqualTo("y"),
                () -> assertThat(result.text(2)).isEqualTo("z"),
                () -> assertThat(result.text(3)).isEmpty());
    }

    @Test
    @DisplayName("poll count depends on copied tokens rather than source size")
    void pollsAtDocumentedIntervals() {
        final TokenBuffer small = oneTokenPerCharacter(40);
        final TokenBuffer large = oneTokenPerCharacter(4_096);
        final AtomicInteger smallChecks = new AtomicInteger();
        final AtomicInteger largeChecks = new AtomicInteger();
        final AtomicInteger intervalChecks = new AtomicInteger();

        TokenBuffer.builder(small.unit(), LexKind.KINDS.vocabulary())
                .appendShifted(small, 0, 40, 0, neverCancelled(smallChecks));
        TokenBuffer.builder(large.unit(), LexKind.KINDS.vocabulary())
                .appendShifted(large, 0, 40, 0, neverCancelled(largeChecks));
        TokenBuffer.builder(large.unit(), LexKind.KINDS.vocabulary())
                .appendShifted(large, 0, 2_048, 0, neverCancelled(intervalChecks));

        assertAll(
                () -> assertThat(smallChecks).hasValue(1),
                () -> assertThat(largeChecks).hasValue(1),
                () -> assertThat(intervalChecks).hasValue(3));
    }

    @Test
    @DisplayName("pre-cancellation happens before diagnostics shift or token copying")
    void observesPreCancellationAtomically() {
        final TokenBuffer source = simple("a");
        final TokenBuffer.Builder destination = TokenBuffer.builder(
                source.unit(), LexKind.KINDS.vocabulary());

        assertThatThrownBy(() -> destination.appendShifted(source, 0, 1, 0, () -> true))
                .isInstanceOf(CancelledException.class);
        assertThat(destination.build(0).size()).isEqualTo(1);
    }

    @Test
    @DisplayName("cancellation after one interval leaves exactly 1024 copied tokens")
    void leavesCopiedPrefixOnMidLoopCancellation() {
        final TokenBuffer source = oneTokenPerCharacter(LexOptions.CANCELLATION_INTERVAL + 1);
        final AtomicInteger checks = new AtomicInteger();
        final TokenBuffer.Builder destination = TokenBuffer.builder(
                source.unit(), LexKind.KINDS.vocabulary());

        assertThatThrownBy(() -> destination.appendShifted(
                source, 0, LexOptions.CANCELLATION_INTERVAL + 1, 0,
                () -> checks.incrementAndGet() >= 2)).isInstanceOf(CancelledException.class);
        final TokenBuffer partial = destination.build(LexOptions.CANCELLATION_INTERVAL);

        assertAll(
                () -> assertThat(checks).hasValue(2),
                () -> assertThat(partial.size()).isEqualTo(LexOptions.CANCELLATION_INTERVAL + 1),
                () -> assertThat(partial.endOffset()).isEqualTo(LexOptions.CANCELLATION_INTERVAL));
    }

    @Test
    @DisplayName("shifted append supports fluent chaining")
    void returnsSameBuilder() {
        final TokenBuffer source = simple("a");
        final TokenBuffer.Builder builder = TokenBuffer.builder(source.unit(), LexKind.KINDS.vocabulary());

        assertThat(builder.appendShifted(source, 0, 0, 0)).isSameAs(builder);
    }

    @Test
    @DisplayName("copying a range without diagnostics allocates no diagnostic result column")
    void omitsDiagnosticsOutsideRange() {
        final SourceUnit unit = TestLexers.unit("ab");
        final TokenBuffer source = TokenBuffer.builder(unit, LexKind.KINDS.vocabulary())
                .add(kind(LexKind.IDENT), 0, 0)
                .diagnostic(diagnostic(unit.span(0, 1), "first"))
                .add(kind(LexKind.IDENT), 1, 0)
                .build(2);

        final TokenBuffer result = TokenBuffer.builder(unit, LexKind.KINDS.vocabulary(), 1)
                .appendShifted(source, 1, 2, 0)
                .build(2);

        assertThat(result.hasDiagnostics()).isFalse();
    }

    @Test
    @DisplayName("the destination end determines the final copied token width")
    void derivesLastCopiedTokenEndFromDestination() {
        final TokenBuffer source = simple("a+b");
        final SourceUnit destination = TestLexers.unit("a+bbb");

        final TokenBuffer result = TokenBuffer.builder(destination, LexKind.KINDS.vocabulary(), 2)
                .appendShifted(source, 2, 3, 0)
                .build(5);

        assertThat(result.text(0)).isEqualTo("bbb");
    }

    @Test
    @DisplayName("descending starts across two shifted appends are reported by build")
    void defersCrossAppendOrderingValidationToBuild() {
        final TokenBuffer source = simple("a+b");
        final TokenBuffer.Builder builder = TokenBuffer.builder(
                source.unit(), LexKind.KINDS.vocabulary(), 2)
                .appendShifted(source, 2, 3, 0)
                .appendShifted(source, 0, 1, 0);

        assertThatIllegalStateException().isThrownBy(() -> builder.build(3))
                .withMessageContaining("invariant T2")
                .withMessageContaining("token 1");
    }

    /**
     * Builds one error diagnostic anchored at a literal span.
     *
     * @param span the primary location
     * @param text the headline and label text
     * @return the immutable diagnostic
     */
    @NotNull
    private static Diagnostic diagnostic(@NotNull final Span span, @NotNull final String text) {
        return Diagnostic.builder(Severity.ERROR, Message.text(text)).primary(span, text).build();
    }

    /**
     * Tokenizes basic fixture text without optional metadata.
     *
     * @param text the source contents
     * @return the complete simple-lexer buffer
     */
    @NotNull
    private static TokenBuffer simple(@NotNull final String text) {
        return Tokenizer.tokenize(TestLexers.unit(text), LexKind.KINDS.vocabulary(), TestLexers.SIMPLE);
    }

    /**
     * Builds a buffer with one identifier token per UTF-16 code unit.
     *
     * @param count the number of source units and real tokens
     * @return the complete token buffer
     */
    @NotNull
    private static TokenBuffer oneTokenPerCharacter(final int count) {
        final SourceUnit unit = TestLexers.unit("x".repeat(count));
        final TokenBuffer.Builder builder = TokenBuffer.builder(unit, LexKind.KINDS.vocabulary());
        for (int index = 0; index < count; index++) {
            builder.add(kind(LexKind.IDENT), index, 0);
        }
        return builder.build(count);
    }

    /**
     * Creates a polling token that records checks and never cancels.
     *
     * @param checks the counter to increment
     * @return the recording cancellation token
     */
    @NotNull
    private static Cancellation neverCancelled(@NotNull final AtomicInteger checks) {
        return () -> checks.incrementAndGet() < 0;
    }

    /**
     * Resolves one fixture declaration.
     *
     * @param declaration the declaration to resolve
     * @return the registered syntax kind
     */
    @NotNull
    private static SyntaxKind kind(@NotNull final LexKind declaration) {
        return TestLexers.kind(declaration);
    }
}
