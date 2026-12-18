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

package de.splatgames.aether.nodes.ide.relex;

import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.lex.GrammarBugPolicy;
import de.splatgames.aether.nodes.lex.LexCodes;
import de.splatgames.aether.nodes.lex.LexContext;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.LexerContractException;
import de.splatgames.aether.nodes.lex.ModeTable;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies restart selection, synchronization, fallbacks and public validation for incremental relexing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IncrementalRelexerTest {

    /**
     * Lexer that violates progress only when the current unit is {@code x}.
     */
    @NotNull
    private static final Lexer BREAKS_ON_X = cx -> {
        if (cx.peek() != 'x') {
            cx.advance();
        }
        return RelexTestLanguage.KINDS.kind(RelexTestLanguage.TestKind.IDENT);
    };

    /**
     * Lexer that incorrectly derives token kinds from the configured range start.
     */
    @NotNull
    private static final Lexer RANGE_START_DEPENDENT = cx -> {
        cx.advanceCodePoint();
        return cx.tokenStart() == cx.rangeStart()
                ? RelexTestLanguage.KINDS.kind(RelexTestLanguage.TestKind.NUM)
                : RelexTestLanguage.KINDS.kind(RelexTestLanguage.TestKind.IDENT);
    };

    /**
     * Lexer that encodes an absolute token offset in a diagnostic message.
     */
    @NotNull
    private static final Lexer ABSOLUTE_DIAGNOSTIC = cx -> {
        if (cx.peek() == 'q') {
            cx.error(LexCodes.MALFORMED_NUMBER, Message.text("q at offset " + cx.tokenStart()));
        }
        cx.advanceCodePoint();
        return RelexTestLanguage.KINDS.kind(RelexTestLanguage.TestKind.IDENT);
    };

    @Test
    @DisplayName("the factory validates required recording options and exposes its configuration")
    void validatesFactoryConfiguration() {
        final ModeTable table = RelexTestLanguage.table();
        final LexOptions valid = RelexTestLanguage.options(table);
        final IncrementalRelexer relexer = IncrementalRelexer.of(
                RelexTestLanguage.BASE_RESTART, RelexTestLanguage.KINDS.vocabulary(), valid);

        assertThat(relexer.lexer()).isSameAs(RelexTestLanguage.BASE_RESTART);
        assertThat(relexer.vocabulary()).isSameAs(RelexTestLanguage.KINDS.vocabulary());
        assertThat(relexer.options()).isSameAs(valid);
        assertThat(relexer.toString()).startsWith("IncrementalRelexer[LexOptions[").endsWith("]]");
        assertThatNullPointerException()
                .isThrownBy(() -> IncrementalRelexer.of(null, RelexTestLanguage.KINDS.vocabulary(), valid))
                .withMessage("lexer");
        assertThatNullPointerException()
                .isThrownBy(() -> IncrementalRelexer.of(RelexTestLanguage.BASE_RESTART, null, valid))
                .withMessage("vocabulary");
        assertThatNullPointerException()
                .isThrownBy(() -> IncrementalRelexer.of(
                        RelexTestLanguage.BASE_RESTART, RelexTestLanguage.KINDS.vocabulary(), null))
                .withMessage("options");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> IncrementalRelexer.of(RelexTestLanguage.BASE_RESTART,
                        RelexTestLanguage.KINDS.vocabulary(), LexOptions.defaults().withLookahead(true)))
                .withMessage("options must record mode states: use LexOptions.withStates(table)");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> IncrementalRelexer.of(RelexTestLanguage.BASE_RESTART,
                        RelexTestLanguage.KINDS.vocabulary(), LexOptions.defaults().withStates(table)))
                .withMessage("options must record lookahead extents: use LexOptions.withLookahead(true)");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> IncrementalRelexer.of(RelexTestLanguage.BASE_RESTART,
                        RelexTestLanguage.KINDS.vocabulary(), valid.withRange(0, 1)))
                .withMessage("options must cover the whole unit; remove withRange");
    }

    @Test
    @DisplayName("tokenize and relex reject null arguments by parameter name")
    void rejectsNullOperationArguments() {
        final IncrementalRelexer relexer = relexer(RelexTestLanguage.BASE_RESTART, RelexTestLanguage.table());
        final SourceUnit unit = RelexTestLanguage.unit("a");
        final TokenBuffer previous = relexer.tokenize(unit);
        final TextDelta delta = new TextDelta(0, 0, 0);

        assertThatNullPointerException().isThrownBy(() -> relexer.tokenize(null)).withMessage("unit");
        assertThatNullPointerException()
                .isThrownBy(() -> relexer.tokenize(unit, null))
                .withMessage("cancellation");
        assertThatNullPointerException()
                .isThrownBy(() -> relexer.relex(null, unit, delta))
                .withMessage("previous");
        assertThatNullPointerException()
                .isThrownBy(() -> relexer.relex(previous, null, delta))
                .withMessage("unit");
        assertThatNullPointerException()
                .isThrownBy(() -> relexer.relex(previous, unit, null))
                .withMessage("delta");
        assertThatNullPointerException()
                .isThrownBy(() -> relexer.relex(previous, unit, delta, null))
                .withMessage("cancellation");
    }

    @Test
    @DisplayName("relex validates previous-buffer identities and incremental columns in order")
    void validatesPreviousBuffer() {
        final ModeTable table = RelexTestLanguage.table();
        final IncrementalRelexer relexer = relexer(RelexTestLanguage.BASE_RESTART, table);
        final SourceUnit oldUnit = RelexTestLanguage.unit("abc");
        final SourceUnit newUnit = RelexTestLanguage.unit("abc");
        final TextDelta unchanged = new TextDelta(0, 0, 0);
        final TokenBuffer foreignVocabulary = RelexResultTest.buffer("abc", true, true, 0, 3);
        final TokenBuffer noColumns = Tokenizer.tokenize(
                oldUnit, RelexTestLanguage.KINDS.vocabulary(), RelexTestLanguage.BASE_RESTART);
        final TokenBuffer statesOnly = Tokenizer.tokenize(oldUnit, RelexTestLanguage.KINDS.vocabulary(),
                RelexTestLanguage.BASE_RESTART, LexOptions.defaults().withStates(table));
        final ModeTable otherTable = RelexTestLanguage.table();
        final TokenBuffer otherStates = Tokenizer.tokenize(oldUnit, RelexTestLanguage.KINDS.vocabulary(),
                RelexTestLanguage.BASE_RESTART, RelexTestLanguage.options(otherTable));
        final TokenBuffer ranged = Tokenizer.tokenize(oldUnit, RelexTestLanguage.KINDS.vocabulary(),
                RelexTestLanguage.BASE_RESTART, RelexTestLanguage.options(table).withRange(1, LexOptions.TO_END));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> relexer.relex(foreignVocabulary, newUnit, unchanged))
                .withMessage("previous tokens use a different vocabulary");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> relexer.relex(noColumns, newUnit, unchanged))
                .withMessage("previous tokens lack incremental data: tokenize with this relexer's options");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> relexer.relex(statesOnly, newUnit, unchanged))
                .withMessage("previous tokens lack incremental data: tokenize with this relexer's options");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> relexer.relex(otherStates, newUnit, unchanged))
                .withMessage("previous tokens use a different mode table");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> relexer.relex(ranged, newUnit, unchanged))
                .withMessage("previous tokens must cover their whole unit");
    }

    @Test
    @DisplayName("relex rejects deltas beyond either text or with unequal suffix lengths")
    void validatesDeltaLengths() {
        final IncrementalRelexer relexer = relexer(RelexTestLanguage.BASE_RESTART, RelexTestLanguage.table());
        final TokenBuffer previous = relexer.tokenize(RelexTestLanguage.unit("abc"));
        final SourceUnit shorter = RelexTestLanguage.unit("ab");
        final SourceUnit same = RelexTestLanguage.unit("abc");

        assertThatIllegalArgumentException()
                .isThrownBy(() -> relexer.relex(previous, same, new TextDelta(3, 4, 3)))
                .withMessage("delta TextDelta[start=3, oldEnd=4, newEnd=3] "
                        + "does not fit texts of length 3 and 3");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> relexer.relex(previous, shorter, new TextDelta(2, 2, 3)))
                .withMessage("delta TextDelta[start=2, oldEnd=2, newEnd=3] "
                        + "does not fit texts of length 3 and 2");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> relexer.relex(previous, shorter, new TextDelta(1, 1, 1)))
                .withMessage("delta TextDelta[start=1, oldEnd=1, newEnd=1] "
                        + "does not fit texts of length 3 and 2");
    }

    @Test
    @DisplayName("ordinary edits produce the documented replacement intervals")
    void relexesOrdinaryEdits() {
        assertCase("ab", replacement(2, 2, "c"), 0, 2, 2, false);
        assertCase("abcd", replacement(2, 2, " "), 0, 2, 4, false);
        assertCase("a + 1\n".repeat(1_000), replacement(2, 2, "\"x\""), 0, 2, 5, true);
        assertCase("a + 1\n".repeat(1_000), replacement(3002, 3002, "x"), 3000, 2, 3, true);
        assertCase("a \"x${b + c}y\" d\n", replacement(9, 9, "q"), 2, 6, 7, true);
        assertCase("a + bc", replacement(6, 6, "d"), 4, 2, 2, false);
        assertCase("a + b", replacement(0, 5, ""), 0, 6, 1, false);
        assertCase("", replacement(0, 0, "a + b"), 0, 1, 6, false);
    }

    @Test
    @DisplayName("restart and synchronization step back across zero-width tokens")
    void stepsBackAcrossSharedOffsets() {
        assertCase("\n   ", replacement(2, 3, "\n"), 0, 4, 7, false);
        assertCase(" bcx\"y${z}w\"\n  {c*/", replacement(12, 12, "*/"), 2, 7, 9, true);
        assertCase("a b c", replacement(0, 2, ""), 0, 2, 0, true);
    }

    @Test
    @DisplayName("edits inside a non-restartable string mode return to its base-state token")
    void backsUpOutOfNonRestartableMode() {
        final RelexResult result = assertCase(
                "a \"x${b + c}y\" d\n", replacement(9, 9, "q"), 2, 6, 7, true);

        assertThat(result.firstChanged()).isEqualTo(2);
    }

    @Test
    @DisplayName("unclosed strings relex to EOF while a closed inserted string resynchronizes")
    @Timeout(60)
    void handlesLongModeChanges() {
        final String text = "a + 1\n".repeat(1_000);
        final ModeTable table = RelexTestLanguage.table();
        final IncrementalRelexer relexer = relexer(RelexTestLanguage.BASE_RESTART, table);
        final TokenBuffer original = relexer.tokenize(RelexTestLanguage.unit(text));
        final TextReplacement openQuote = replacement(0, 0, "\"");
        final SourceUnit quotedUnit = RelexTestLanguage.unit(openQuote.applyTo(text));
        final RelexResult quoted = relexer.relex(original, quotedUnit, TextDelta.of(openQuote));

        assertResult(relexer, original, quotedUnit, quoted, 0, 6_001, 4, false, true);

        final TextReplacement removeQuote = replacement(0, 1, "");
        final SourceUnit restoredUnit = RelexTestLanguage.unit(text);
        final RelexResult restored = relexer.relex(quoted.tokens(), restoredUnit, TextDelta.of(removeQuote));
        assertResult(relexer, quoted.tokens(), restoredUnit, restored, 0, 4, 6_001, false, true);

        final TextReplacement closed = replacement(2, 2, "\"x\"");
        final SourceUnit closedUnit = RelexTestLanguage.unit(closed.applyTo(text));
        final RelexResult synchronizedResult = relexer.relex(original, closedUnit, TextDelta.of(closed));
        assertResult(relexer, original, closedUnit, synchronizedResult, 0, 2, 5, true, true);
    }

    @Test
    @DisplayName("token dumps preserve literal offsets, flags and lookahead")
    void producesDocumentedDumps() {
        final RelexResult merged = assertCase("ab", replacement(2, 2, "c"), 0, 2, 2, false);
        final IncrementalRelexer relexer = relexer(RelexTestLanguage.BASE_RESTART, RelexTestLanguage.table());
        final TokenBuffer indentation = relexer.tokenize(RelexTestLanguage.unit("\n  a"));

        assertThat(merged.tokens().dump()).isEqualTo("""
                IDENT@0..3 "abc" [JOINT_WITH_NEXT,AT_LINE_START] {lookahead=4}
                EOF@3..3 "" {state=-1}
                """);
        assertThat(indentation.dump()).isEqualTo("""
                INDENT@0..0 "" [AT_LINE_START]
                NL@0..1 "\\n" {lookahead=2}
                WS@1..3 "  " {lookahead=4}
                IDENT@3..4 "a" [JOINT_WITH_NEXT,PRECEDED_BY_NEWLINE,AT_LINE_START] {lookahead=5}
                EOF@4..4 "" {state=-1}
                """);
    }

    @Test
    @DisplayName("derived flags on a reused tail are recomputed from edited neighbours")
    void recomputesDerivedTailFlags() {
        final RelexResult result = assertCase("a \nb c", replacement(2, 3, " "), 0, 3, 2, true);
        final int tailIndex = result.firstChanged() + result.inserted();

        assertThat(result.tokens().kind(tailIndex).name()).isEqualTo("IDENT");
        assertThat(result.tokens().text(tailIndex)).isEqualTo("b");
        assertThat(TokenFlags.describe(result.tokens().flags(tailIndex))).isEmpty();
    }

    @Test
    @DisplayName("CRLF and surrogate-pair splits still equal full tokenization")
    void handlesUtf16BoundaryEdits() {
        assertEquivalentCase("a\r\nb", replacement(2, 2, "x"));
        assertEquivalentCase("😀", replacement(1, 1, "x"));
    }

    @Test
    @DisplayName("a length-consistent but false delta remains detectable by the verifier")
    void exposesMisdescribedDelta() {
        final ModeTable table = RelexTestLanguage.table();
        final IncrementalRelexer relexer = relexer(RelexTestLanguage.ALL_RESTART, table);
        final TokenBuffer previous = relexer.tokenize(RelexTestLanguage.unit("a+b"));
        final SourceUnit changed = RelexTestLanguage.unit("a-b");

        final RelexResult result = relexer.relex(previous, changed, new TextDelta(0, 0, 0));

        assertThat(result.tokens().source().slice(0, 3)).isEqualTo("a-b");
        assertThat(RelexVerifier.firstDifference(result.tokens(), relexer.tokenize(changed))).isNotNull();
    }

    @Test
    @DisplayName("a range-start-dependent lexer is detected as incompatible with incremental relexing")
    void exposesRangeStartDependentLexer() {
        final IncrementalRelexer relexer = relexer(RANGE_START_DEPENDENT, RelexTestLanguage.table());
        final TokenBuffer previous = relexer.tokenize(RelexTestLanguage.unit("ab cd"));
        final TextReplacement edit = replacement(5, 5, "e");
        final SourceUnit changed = RelexTestLanguage.unit(edit.applyTo("ab cd"));

        final RelexResult result = relexer.relex(previous, changed, TextDelta.of(edit));

        assertThat(result.incremental()).isTrue();
        assertThat(RelexVerifier.firstDifference(result.tokens(), relexer.tokenize(changed)))
                .isEqualTo("kind differs at token 4: incremental=NUM, full=IDENT");
    }

    @Test
    @DisplayName("a shifted diagnostic tail uses full tokenization")
    void fallsBackForShiftedDiagnosticTail() {
        final IncrementalRelexer relexer = relexer(ABSOLUTE_DIAGNOSTIC, RelexTestLanguage.table());
        final TokenBuffer previous = relexer.tokenize(RelexTestLanguage.unit("a q"));
        final TextReplacement edit = replacement(0, 0, "b ");
        final SourceUnit changed = RelexTestLanguage.unit(edit.applyTo("a q"));

        final RelexResult result = relexer.relex(previous, changed, TextDelta.of(edit));

        assertFullFallback(relexer, previous, changed, result);
    }

    @Test
    @DisplayName("a full mode table never creates a false synchronization on the uninterned sentinel")
    void avoidsUninternedSynchronization() {
        final ModeTable table = ModeTable.create(LexOptions.defaults().initialModes(), 2);
        final IncrementalRelexer relexer = relexer(RelexTestLanguage.ALL_RESTART, table);
        final String text = "bcx\"y${z}w\"${}${x\"y${z}w\"x\"y${z}w\"+bcbcx\"y${z}w\"\"{+{";
        final TokenBuffer previous = relexer.tokenize(RelexTestLanguage.unit(text));
        final TextReplacement edit = replacement(22, 23, "\"");
        final SourceUnit changed = RelexTestLanguage.unit(edit.applyTo(text));

        final RelexResult result = relexer.relex(previous, changed, TextDelta.of(edit));

        assertEquivalent(relexer, previous, changed, result);
    }

    @Test
    @DisplayName("a previous token-limit diagnostic causes an exact full fallback")
    void fallsBackForPreviousTokenLimit() {
        final ModeTable table = RelexTestLanguage.table();
        final LexOptions options = RelexTestLanguage.options(table).withMaxTokens(20);
        final IncrementalRelexer relexer = IncrementalRelexer.of(
                RelexTestLanguage.BASE_RESTART, RelexTestLanguage.KINDS.vocabulary(), options);
        final TokenBuffer previous = relexer.tokenize(RelexTestLanguage.unit("a + 1\n".repeat(20)));
        final TextReplacement edit = replacement(0, 0, "x");
        final SourceUnit changed = RelexTestLanguage.unit(edit.applyTo("a + 1\n".repeat(20)));

        final RelexResult result = relexer.relex(previous, changed, TextDelta.of(edit));

        assertThat(previous.diagnostics()).anyMatch(diagnostic -> diagnostic.code() == LexCodes.TOO_MANY_TOKENS);
        assertFullFallback(relexer, previous, changed, result);
    }

    @Test
    @DisplayName("insertion that reaches the token limit uses full tokenization")
    void fallsBackWhenInsertionReachesTokenLimit() {
        final ModeTable table = RelexTestLanguage.table();
        final LexOptions options = RelexTestLanguage.options(table).withMaxTokens(20);
        final IncrementalRelexer relexer = IncrementalRelexer.of(
                RelexTestLanguage.BASE_RESTART, RelexTestLanguage.KINDS.vocabulary(), options);
        final String text = "a ".repeat(9);
        final TokenBuffer previous = relexer.tokenize(RelexTestLanguage.unit(text));
        final TextReplacement edit = replacement(text.length(), text.length(), " b c d");
        final SourceUnit changed = RelexTestLanguage.unit(edit.applyTo(text));

        final RelexResult result = relexer.relex(previous, changed, TextDelta.of(edit));

        assertFullFallback(relexer, previous, changed, result);
        assertThat(result.tokens().diagnostics())
                .anyMatch(diagnostic -> diagnostic.code() == LexCodes.TOO_MANY_TOKENS);
    }

    @Test
    @DisplayName("a synchronized tail that reaches the token limit uses full tokenization")
    void fallsBackWhenResynchronizedTailReachesTokenLimit() {
        final ModeTable table = RelexTestLanguage.table();
        final LexOptions options = RelexTestLanguage.options(table).withMaxTokens(20);
        final IncrementalRelexer relexer = IncrementalRelexer.of(
                RelexTestLanguage.BASE_RESTART, RelexTestLanguage.KINDS.vocabulary(), options);
        final String text = "a b c d e f g h i";
        final TokenBuffer previous = relexer.tokenize(RelexTestLanguage.unit(text));
        final TextReplacement edit = replacement(8, 8, "x y ");
        final SourceUnit changed = RelexTestLanguage.unit(edit.applyTo(text));

        final RelexResult result = relexer.relex(previous, changed, TextDelta.of(edit));

        assertFullFallback(relexer, previous, changed, result);
        assertThat(result.tokens().diagnostics())
                .anyMatch(diagnostic -> diagnostic.code() == LexCodes.TOO_MANY_TOKENS);
    }

    @Test
    @DisplayName("a mode-depth diagnostic produced in the edited region causes a full fallback")
    void fallsBackForNewModeDepthDiagnostic() {
        final ModeTable table = RelexTestLanguage.table();
        final LexOptions options = RelexTestLanguage.options(table).withMaxModeDepth(3);
        final IncrementalRelexer relexer = IncrementalRelexer.of(
                RelexTestLanguage.BASE_RESTART, RelexTestLanguage.KINDS.vocabulary(), options);
        final TokenBuffer previous = relexer.tokenize(RelexTestLanguage.unit(""));
        final String nested = "\"a${\"b${c}";
        final SourceUnit changed = RelexTestLanguage.unit(nested);

        final RelexResult result = relexer.relex(previous, changed, new TextDelta(0, 0, nested.length()));

        assertThat(previous.diagnostics()).isEmpty();
        assertFullFallback(relexer, previous, changed, result);
        assertThat(result.tokens().diagnostics())
                .anyMatch(diagnostic -> diagnostic.code() == LexCodes.MODE_DEPTH_EXCEEDED);
    }

    @Test
    @DisplayName("a contract diagnostic produced in the edited region causes a full fallback")
    void fallsBackForNewContractDiagnostic() {
        final ModeTable table = RelexTestLanguage.table();
        final IncrementalRelexer relexer = relexer(BREAKS_ON_X, table);
        final TokenBuffer previous = relexer.tokenize(RelexTestLanguage.unit("a"));
        final SourceUnit changed = RelexTestLanguage.unit("ax");

        final RelexResult result = relexer.relex(previous, changed, new TextDelta(1, 1, 2));

        assertThat(previous.diagnostics()).isEmpty();
        assertFullFallback(relexer, previous, changed, result);
        assertThat(result.tokens().diagnostics())
                .anyMatch(diagnostic -> diagnostic.code() == LexCodes.LEXER_CONTRACT_VIOLATED);
    }

    @Test
    @DisplayName("a previous mode-depth diagnostic causes an exact full fallback")
    void fallsBackForPreviousModeDepth() {
        final ModeTable table = RelexTestLanguage.table();
        final LexOptions options = RelexTestLanguage.options(table).withMaxModeDepth(3);
        final IncrementalRelexer relexer = IncrementalRelexer.of(
                RelexTestLanguage.BASE_RESTART, RelexTestLanguage.KINDS.vocabulary(), options);
        final String text = "\"a${\"b${c}";
        final TokenBuffer previous = relexer.tokenize(RelexTestLanguage.unit(text));
        final SourceUnit changed = RelexTestLanguage.unit(text + "x");
        final TextDelta delta = new TextDelta(text.length(), text.length(), text.length() + 1);

        final RelexResult result = relexer.relex(previous, changed, delta);

        assertThat(previous.diagnostics()).anyMatch(diagnostic -> diagnostic.code() == LexCodes.MODE_DEPTH_EXCEEDED);
        assertFullFallback(relexer, previous, changed, result);
    }

    @Test
    @DisplayName("a previous lexer-contract diagnostic causes an exact full fallback")
    void fallsBackForPreviousContractDiagnostic() {
        final Lexer broken = cx -> RelexTestLanguage.KINDS.kind(RelexTestLanguage.TestKind.IDENT);
        final ModeTable table = RelexTestLanguage.table();
        final IncrementalRelexer relexer = relexer(broken, table);
        final TokenBuffer previous = relexer.tokenize(RelexTestLanguage.unit("a"));
        final SourceUnit changed = RelexTestLanguage.unit("ab");

        final RelexResult result = relexer.relex(previous, changed, new TextDelta(1, 1, 2));

        assertThat(previous.diagnostics())
                .anyMatch(diagnostic -> diagnostic.code() == LexCodes.LEXER_CONTRACT_VIOLATED);
        assertFullFallback(relexer, previous, changed, result);
    }

    @Test
    @DisplayName("EOF diagnostics that cannot be attached incrementally cause a full fallback")
    void fallsBackForEofDiagnostics() {
        final ModeTable table = RelexTestLanguage.table();
        final IncrementalRelexer relexer = relexer(new FinishDiagnosticLexer(), table);
        final TokenBuffer previous = relexer.tokenize(RelexTestLanguage.unit(""));
        final SourceUnit changed = RelexTestLanguage.unit("");

        final RelexResult result = relexer.relex(previous, changed, new TextDelta(0, 0, 0));

        assertFullFallback(relexer, previous, changed, result);
    }

    @Test
    @DisplayName("throwing grammar-bug policy propagates a no-progress lexer contract failure")
    void propagatesThrowingContractFailure() {
        final ModeTable table = RelexTestLanguage.table();
        final LexOptions options = RelexTestLanguage.options(table).withContractPolicy(GrammarBugPolicy.THROW);
        final IncrementalRelexer relexer = IncrementalRelexer.of(
                BREAKS_ON_X, RelexTestLanguage.KINDS.vocabulary(), options);
        final TokenBuffer previous = relexer.tokenize(RelexTestLanguage.unit("a"));
        final SourceUnit changed = RelexTestLanguage.unit("ax");

        assertThatThrownBy(() -> relexer.relex(previous, changed, new TextDelta(1, 1, 2)))
                .isInstanceOf(LexerContractException.class);
    }

    /**
     * Creates a configured relexer around one table and lexer.
     *
     * @param lexer the lexer callback
     * @param table the shared state table
     * @return a new relexer
     */
    @NotNull
    private static IncrementalRelexer relexer(@NotNull final Lexer lexer, @NotNull final ModeTable table) {
        return IncrementalRelexer.of(
                lexer, RelexTestLanguage.KINDS.vocabulary(), RelexTestLanguage.options(table));
    }

    /**
     * Creates a concise replacement value.
     *
     * @param start the inclusive start
     * @param end the exclusive end
     * @param text the replacement text
     * @return the replacement
     */
    @NotNull
    private static TextReplacement replacement(final int start, final int end, @NotNull final String text) {
        return new TextReplacement(TextRange.of(start, end), text);
    }

    /**
     * Runs one edit and checks literal result metadata plus full-tokenization equivalence.
     *
     * @param before the original text
     * @param edit the edit to apply
     * @param firstChanged expected first changed index
     * @param removed expected removed count
     * @param inserted expected inserted count
     * @param resynchronized expected suffix-reuse flag
     * @return the checked result
     */
    @NotNull
    private static RelexResult assertCase(@NotNull final String before, @NotNull final TextReplacement edit,
                                          final int firstChanged, final int removed, final int inserted,
                                          final boolean resynchronized) {
        final ModeTable table = RelexTestLanguage.table();
        final IncrementalRelexer relexer = relexer(RelexTestLanguage.BASE_RESTART, table);
        final TokenBuffer previous = relexer.tokenize(RelexTestLanguage.unit(before));
        final SourceUnit changed = RelexTestLanguage.unit(edit.applyTo(before));
        final RelexResult result = relexer.relex(previous, changed, TextDelta.of(edit));

        assertResult(relexer, previous, changed, result,
                firstChanged, removed, inserted, resynchronized, true);
        return result;
    }

    /**
     * Runs one edit where only equivalence and structural invariants are literal contracts.
     *
     * @param before the original text
     * @param edit the edit to apply
     */
    private static void assertEquivalentCase(@NotNull final String before, @NotNull final TextReplacement edit) {
        final ModeTable table = RelexTestLanguage.table();
        final IncrementalRelexer relexer = relexer(RelexTestLanguage.BASE_RESTART, table);
        final TokenBuffer previous = relexer.tokenize(RelexTestLanguage.unit(before));
        final SourceUnit changed = RelexTestLanguage.unit(edit.applyTo(before));
        final RelexResult result = relexer.relex(previous, changed, TextDelta.of(edit));

        assertEquivalent(relexer, previous, changed, result);
    }

    /**
     * Checks exact metadata and delegates structural equivalence checks.
     *
     * @param relexer the configured relexer
     * @param previous the previous buffer
     * @param changed the edited unit
     * @param result the incremental result
     * @param firstChanged expected first changed index
     * @param removed expected removed count
     * @param inserted expected inserted count
     * @param resynchronized expected suffix-reuse flag
     * @param incremental expected incremental flag
     */
    private static void assertResult(@NotNull final IncrementalRelexer relexer,
                                     @NotNull final TokenBuffer previous, @NotNull final SourceUnit changed,
                                     @NotNull final RelexResult result, final int firstChanged, final int removed,
                                     final int inserted, final boolean resynchronized, final boolean incremental) {
        assertThat(result.firstChanged()).isEqualTo(firstChanged);
        assertThat(result.removed()).isEqualTo(removed);
        assertThat(result.inserted()).isEqualTo(inserted);
        assertThat(result.resynchronized()).isEqualTo(resynchronized);
        assertThat(result.incremental()).isEqualTo(incremental);
        assertEquivalent(relexer, previous, changed, result);
    }

    /**
     * Checks full-tokenization equality, size accounting and shifted-tail identity.
     *
     * @param relexer the configured relexer
     * @param previous the previous buffer
     * @param changed the edited unit
     * @param result the incremental result
     */
    private static void assertEquivalent(@NotNull final IncrementalRelexer relexer,
                                         @NotNull final TokenBuffer previous, @NotNull final SourceUnit changed,
                                         @NotNull final RelexResult result) {
        final TokenBuffer full = relexer.tokenize(changed);
        assertThat(RelexVerifier.firstDifference(result.tokens(), full)).isNull();
        assertThat(result.tokens().size())
                .isEqualTo(previous.size() - result.removed() + result.inserted());
        if (result.resynchronized()) {
            assertShiftedTail(previous, result);
        }
    }

    /**
     * Checks every reused suffix token against its previous shifted counterpart.
     *
     * @param previous the previous buffer
     * @param result the relex result with a reused suffix
     */
    private static void assertShiftedTail(@NotNull final TokenBuffer previous, @NotNull final RelexResult result) {
        final int oldStart = result.firstChanged() + result.removed();
        final int newStart = result.firstChanged() + result.inserted();
        final int shift = result.tokens().endOffset() - previous.endOffset();
        for (int offset = 0; oldStart + offset < previous.size(); offset++) {
            final int oldIndex = oldStart + offset;
            final int newIndex = newStart + offset;
            assertThat(result.tokens().kind(newIndex)).isSameAs(previous.kind(oldIndex));
            assertThat(result.tokens().start(newIndex)).isEqualTo(previous.start(oldIndex) + shift);
            assertThat(result.tokens().state(newIndex)).isEqualTo(previous.state(oldIndex));
            assertThat(result.tokens().lookaheadEnd(newIndex)).isEqualTo(previous.lookaheadEnd(oldIndex) + shift);
            assertThat(result.tokens().flags(newIndex) & TokenFlags.LEXER_SETTABLE)
                    .isEqualTo(previous.flags(oldIndex) & TokenFlags.LEXER_SETTABLE);
        }
    }

    /**
     * Checks the standardized metadata and exact tokens of a full fallback.
     *
     * @param relexer the configured relexer
     * @param previous the previous buffer
     * @param changed the edited unit
     * @param result the fallback result
     */
    private static void assertFullFallback(@NotNull final IncrementalRelexer relexer,
                                           @NotNull final TokenBuffer previous, @NotNull final SourceUnit changed,
                                           @NotNull final RelexResult result) {
        assertResult(relexer, previous, changed, result, 0, previous.size(), result.tokens().size(), false, false);
    }

    /**
     * Emits one finish diagnostic on empty input so the stream must attach it to EOF.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FinishDiagnosticLexer implements Lexer {

        /**
         * Creates the stateless test lexer.
         */
        FinishDiagnosticLexer() {
        }

        /**
         * Consumes an ordinary fallback token if non-empty input is supplied.
         *
         * @param cx the active context
         * @return the identifier kind
         */
        @NotNull
        @Override
        public de.splatgames.aether.nodes.kind.SyntaxKind next(@NotNull final LexContext cx) {
            cx.advanceCodePoint();
            return RelexTestLanguage.KINDS.kind(RelexTestLanguage.TestKind.IDENT);
        }

        /**
         * Reports a diagnostic without a preceding token on empty input.
         *
         * @param cx the completed context
         */
        @Override
        public void finish(@NotNull final LexContext cx) {
            cx.error(LexCodes.UNTERMINATED, Message.text("empty input diagnostic"));
        }
    }
}
