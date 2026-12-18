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

package de.splatgames.aether.nodes.preprocess.token;

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.BracketPair;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.preprocess.OverflowAction;
import de.splatgames.aether.nodes.preprocess.PreprocessLimits;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.ProvenanceDetail;
import de.splatgames.aether.nodes.source.SourceLimits;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies iterative token scanning, Prosser hide sets, limits, diagnostics, and source ownership.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenPreprocessorTest {

    @Test
    @DisplayName("plain significant tokens pass through with their root spellings")
    void copiesPlainTokens() {
        final MiniCpp.Run run = MiniCpp.run("a  /* gap */ + b\n", MacroTable.empty());

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("a + b"),
                () -> assertThat(run.output().report().steps()).isZero(),
                () -> assertThat(run.output().report().outputSize()).isEqualTo(3),
                () -> assertThat(run.output().location(0)).isEqualTo(run.root().span(0, 1)),
                () -> assertThat(run.output().location(1)).isEqualTo(run.root().span(13, 14)),
                () -> assertThat(run.output().diagnostics()).isEmpty(),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("painted function names do not reacquire a following opener")
    void preservesPaintAcrossArgumentBoundary() {
        final MiniCpp.Run run = MiniCpp.run("foo(foo) (2)", MiniCpp.table("foo(x) bar x"));

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("bar foo ( 2 )"),
                () -> assertThat(run.output().report().steps()).isEqualTo(1),
                () -> assertThat(diagnosticMarks(run)).isEmpty());
    }

    @Test
    @DisplayName("rescanning follows Prosser hide-set intersections")
    void rescansWithProsserHideSets() {
        final MiniCpp.Run chained = MiniCpp.run(
                "f(2)(9)", MiniCpp.table("f(a) a*g", "g(a) f(a)"));
        final MiniCpp.Run id = MiniCpp.run("ID(ID)(1)", MiniCpp.table("ID(x) x"));
        final MiniCpp.Run q = MiniCpp.run("q(1)(2)(3)", MiniCpp.table("q(x) x q"));

        assertAll(
                () -> assertThat(MiniCpp.spellings(chained.output())).isEqualTo("2 * 9 * g"),
                () -> assertThat(MiniCpp.spellings(id.output())).isEqualTo("ID ( 1 )"),
                () -> assertThat(MiniCpp.spellings(q.output())).isEqualTo("1 q ( 2 ) ( 3 )"),
                () -> assertThat(diagnosticMarks(chained)).isEmpty(),
                () -> assertThat(diagnosticMarks(id)).isEmpty(),
                () -> assertThat(diagnosticMarks(q)).isEmpty());
    }

    @Test
    @DisplayName("invocation lookahead crosses expansions but never moves backward")
    void peeksAcrossExpansionFrames() {
        final MiniCpp.Run leftParenthesis = MiniCpp.run(
                "E LP )", MiniCpp.table("LP (", "E(x) [x]"));
        final MiniCpp.Run empty = MiniCpp.run(
                "f EMPTY (1)", MiniCpp.table("f(x) (x)", "EMPTY"));
        final MiniCpp.Run acrossLine = MiniCpp.run(
                "obj(2) obj\n(3)", MiniCpp.table("obj f", "f(x) (x)"));

        assertAll(
                () -> assertThat(MiniCpp.spellings(leftParenthesis.output())).isEqualTo("E ( )"),
                () -> assertThat(MiniCpp.spellings(empty.output())).isEqualTo("f ( 1 )"),
                () -> assertThat(MiniCpp.spellings(acrossLine.output())).isEqualTo("( 2 ) ( 3 )"),
                () -> assertThat(diagnosticMarks(leftParenthesis)).isEmpty(),
                () -> assertThat(diagnosticMarks(empty)).isEmpty(),
                () -> assertThat(diagnosticMarks(acrossLine)).isEmpty());
    }

    @Test
    @DisplayName("self and mutual references terminate without suppressing neighbors")
    void terminatesRecursiveDefinitions() {
        final MiniCpp.Run self = MiniCpp.run("self", MiniCpp.table("self self + 1"));
        final MiniCpp.Run mutual = MiniCpp.run("AA BB", MiniCpp.table("AA BB", "BB AA"));

        assertAll(
                () -> assertThat(MiniCpp.spellings(self.output())).isEqualTo("self + 1"),
                () -> assertThat(MiniCpp.spellings(mutual.output())).isEqualTo("AA BB"),
                () -> assertThat(self.output().report().steps()).isEqualTo(1),
                () -> assertThat(mutual.output().report().steps()).isEqualTo(4),
                () -> assertThat(diagnosticMarks(self)).isEmpty(),
                () -> assertThat(diagnosticMarks(mutual)).isEmpty());
    }

    @Test
    @DisplayName("argument pre-expansion is isolated from following root tokens")
    void isolatesArgumentPreExpansion() {
        final MiniCpp.Run run = MiniCpp.run(
                "ID(LPG a) z", MiniCpp.table("ID(x) x", "LPG G(", "G(x) x"));

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("G ( a z"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).containsExactly("AN0441"));
    }

    @Test
    @DisplayName("token pasting handles valid tokens, placemarkers, and rescanning")
    void pastesAndRescansTokens() {
        final MacroTable table = MiniCpp.table(
                "P(a,b) a ## b", "ID(x) x", "ab P(a,b)", "xy 7", "mk(a,b) P(a,b)");
        final MiniCpp.Run arrow = MiniCpp.run("P(-,>)", table);
        final MiniCpp.Run number = MiniCpp.run("P(1e,+)", table);
        final MiniCpp.Run empty = MiniCpp.run("P(,ID)(7)", table);
        final MiniCpp.Run painted = MiniCpp.run("ab", table);
        final MiniCpp.Run eligible = MiniCpp.run("mk(x,y)", table);

        assertAll(
                () -> assertThat(MiniCpp.spellings(arrow.output())).isEqualTo("->"),
                () -> assertThat(MiniCpp.spellings(number.output())).isEqualTo("1e+"),
                () -> assertThat(MiniCpp.spellings(empty.output())).isEqualTo("7"),
                () -> assertThat(MiniCpp.spellings(painted.output())).isEqualTo("ab"),
                () -> assertThat(MiniCpp.spellings(eligible.output())).isEqualTo("7"),
                () -> assertThat(MiniCpp.codes(arrow.diagnostics())).isEmpty(),
                () -> assertThat(MiniCpp.codes(number.diagnostics())).isEmpty(),
                () -> assertThat(MiniCpp.codes(empty.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("invalid pastes retain operands and report once per invocation")
    void recoversInvalidPastesOnce() {
        final MacroTable table = MiniCpp.table("P(a,b) a ## b a ## b");
        final MiniCpp.Run operators = MiniCpp.run("P(+,-)", table);
        final MiniCpp.Run comments = MiniCpp.run("P(/,/) P(.,.)", table);

        assertAll(
                () -> assertThat(MiniCpp.spellings(operators.output())).isEqualTo("+ - + -"),
                () -> assertThat(MiniCpp.codes(operators.diagnostics())).containsExactly("AN0443"),
                () -> assertThat(operators.diagnostics().snapshot().all().getFirst().notes()).hasSize(1),
                () -> assertThat(MiniCpp.spellings(comments.output())).isEqualTo("/ / / / . . . ."),
                () -> assertThat(MiniCpp.codes(comments.diagnostics()))
                        .containsExactly("AN0443", "AN0443"));
    }

    @Test
    @DisplayName("stringization normalizes separation, escaping, emptiness, and newlines")
    void stringizesRawArguments() {
        final MacroTable table = MiniCpp.table("str(x) # x");
        final MiniCpp.Run spacing = MiniCpp.run("str(  a   /* c */  b  )", table);
        final MiniCpp.Run escaping = MiniCpp.run("str( \"a\\n\" '\\'' )", table);
        final MiniCpp.Run empty = MiniCpp.run("str()", table);
        final MiniCpp.Run multiline = MiniCpp.run("str(multi\nline)", table);

        assertAll(
                () -> assertThat(MiniCpp.spellings(spacing.output())).isEqualTo("\"a b\""),
                () -> assertThat(MiniCpp.spellings(escaping.output()))
                        .isEqualTo("\"\\\"a\\\\n\\\" '\\\\''\""),
                () -> assertThat(MiniCpp.spellings(empty.output())).isEqualTo("\"\""),
                () -> assertThat(MiniCpp.spellings(multiline.output())).isEqualTo("\"multi line\""),
                () -> assertThat(MiniCpp.codes(spacing.diagnostics())).isEmpty(),
                () -> assertThat(MiniCpp.codes(escaping.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("optional variadic groups use pre-expanded emptiness and group-local paste")
    void expandsOptionalVariadicGroups() {
        final MacroTable table = MiniCpp.table(
                "EMP",
                "E e",
                "F(...) f(0 __VA_OPT__(,) __VA_ARGS__)",
                "H2(X,...) __VA_OPT__(a X ## X) ## b",
                "H3(X,...) #__VA_OPT__(X ## X X ## X)",
                "M(X,...) __VA_OPT__(X) ## b",
                "N(X,...) a ## __VA_OPT__(X)",
                "O(X,...) __VA_OPT__(X ## X)",
                "Q(X,...) __VA_OPT__(X) X",
                "G(x,...) x __VA_ARGS__");

        final MiniCpp.Run present = MiniCpp.run("F(a,b,c)", table);
        final MiniCpp.Run absent = MiniCpp.run("F() F(EMP)", table);
        final MiniCpp.Run edge = MiniCpp.run("H2(,1) H2(,)", table);
        final MiniCpp.Run stringized = MiniCpp.run("H3(,0)", table);
        final MiniCpp.Run local = MiniCpp.run("M(E,1) N(E,1) O(E,1) Q(E,1)", table);
        final MiniCpp.Run variadic = MiniCpp.run("G(1) G(1,) G(1,2,3)", table);

        assertAll(
                () -> assertThat(MiniCpp.spellings(present.output())).isEqualTo("f ( 0 , a , b , c )"),
                () -> assertThat(MiniCpp.spellings(absent.output())).isEqualTo("f ( 0 ) f ( 0 )"),
                () -> assertThat(MiniCpp.spellings(edge.output())).isEqualTo("a b b"),
                () -> assertThat(MiniCpp.spellings(stringized.output())).isEqualTo("\"\""),
                () -> assertThat(MiniCpp.spellings(local.output())).isEqualTo("eb ae EE e e"),
                () -> assertThat(MiniCpp.spellings(variadic.output())).isEqualTo("1 1 1 2 , 3"),
                () -> assertThat(MiniCpp.codes(present.diagnostics())).isEmpty(),
                () -> assertThat(MiniCpp.codes(local.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("stringize and paste SPI contract failures recover or propagate")
    void enforcesReplacementSpiContracts() {
        final TokenPreprocessor stringize = customEngine(
                StringizeRule.cStyle(KindSet.of(MiniCpp.KINDS.kind(MiniCpp.Kind.STRING))),
                (left, right) -> MiniCpp.KINDS.kind(MiniCpp.Kind.IDENT));
        final TokenPreprocessor failingStringize = customEngine(
                argument -> "a b", PasteRule.relex(MiniCpp.LEXER, MiniCpp.VOCABULARY));
        final TokenPreprocessor invalidPaste = customEngine(
                null, (left, right) -> MiniCpp.KINDS.kind(MiniCpp.Kind.WHITESPACE));
        final Run recovered = run(
                failingStringize, "S(a b)", MiniCpp.table("S(x) # x"));

        assertAll(
                () -> assertThat(MiniCpp.spellings(recovered.output())).isEqualTo("a b"),
                () -> assertThat(diagnosticMarks(recovered)).containsExactly("AN0450@0..1"),
                () -> assertThatIllegalStateException().isThrownBy(() -> run(
                        invalidPaste, "P(a,b)", MiniCpp.table("P(x,y) x ## y"))),
                () -> assertThat(stringize.toString()).contains("TokenPreprocessor"));
    }

    @Test
    @DisplayName("arity failures become one error token while empty arguments remain valid")
    void validatesArity() {
        final MacroTable table = MiniCpp.table(
                "F(x) x", "G() ok", "V(x,...) x __VA_ARGS__", "W(x,y,...) x y");
        final MiniCpp.Run mismatch = MiniCpp.run("F(a,b)", table);
        final MiniCpp.Run zeroMismatch = MiniCpp.run("G(1)", table);
        final MiniCpp.Run oneEmpty = MiniCpp.run("F()", table);
        final MiniCpp.Run zero = MiniCpp.run("G()", table);
        final MiniCpp.Run variadicOne = MiniCpp.run("V()", table);
        final MiniCpp.Run variadicTooFew = MiniCpp.run("W()", table);

        assertAll(
                () -> assertThat(MiniCpp.spellings(mismatch.output())).isEqualTo("F(a,b)"),
                () -> assertThat(mismatch.output().kind(0)).isSameAs(MiniCpp.VOCABULARY.errorToken()),
                () -> assertThat(diagnosticMarks(mismatch)).containsExactly("AN0442@0..6"),
                () -> assertThat(diagnosticMarks(zeroMismatch)).containsExactly("AN0442@0..4"),
                () -> assertThat(MiniCpp.spellings(oneEmpty.output())).isEmpty(),
                () -> assertThat(MiniCpp.spellings(zero.output())).isEqualTo("ok"),
                () -> assertThat(MiniCpp.spellings(variadicOne.output())).isEmpty(),
                () -> assertThat(diagnosticMarks(variadicTooFew)).containsExactly("AN0442@0..3"));
    }

    @Test
    @DisplayName("unterminated invocations are emitted verbatim without rescanning")
    void recoversUnterminatedInvocationLinearly() {
        final MiniCpp.Run run = MiniCpp.run(
                "F(A A", MiniCpp.table("F(x) x", "A 1"));

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("F ( A A"),
                () -> assertThat(diagnosticMarks(run)).containsExactly("AN0441@0..1"),
                () -> assertThat(run.output().report().steps()).isZero());
    }

    @Test
    @DisplayName("step and final output limits reject the first excess unit")
    void enforcesStepAndOutputLimits() {
        final TokenPreprocessor stepEngine = engine(
                PreprocessLimits.defaults().withMaxSteps(3), OverflowAction.ABORT);
        final Run stepRun = run(stepEngine, "E E E E", MiniCpp.table("E x"));
        final TokenPreprocessor outputEngine = engine(
                PreprocessLimits.defaults().withMaxOutputTokens(5), OverflowAction.ABORT);
        final Run outputRun = run(outputEngine, "a b c d e f g", MacroTable.empty());

        assertAll(
                () -> assertThat(stepRun.output().report().steps()).isEqualTo(3),
                () -> assertThat(stepRun.output().report().budgetExhausted()).isTrue(),
                () -> assertThat(diagnosticMarks(stepRun)).containsExactly("AN0480@6..7"),
                () -> assertThat(MiniCpp.spellings(stepRun.output())).isEqualTo("x x x E"),
                () -> assertThat(outputRun.output().report().outputSize()).isEqualTo(6),
                () -> assertThat(outputRun.output().report().budgetExhausted()).isTrue(),
                () -> assertThat(diagnosticMarks(outputRun)).containsExactly("AN0481@10..11"),
                () -> assertThat(MiniCpp.spellings(outputRun.output())).isEqualTo("a b c d e f"),
                () -> assertThat(outputRun.output().kind(5)).isSameAs(MiniCpp.VOCABULARY.errorToken()));
    }

    @Test
    @DisplayName("a final-output overflow spells the rejected row rather than its invocation")
    void spellsRejectedRowAtOutputLimit() {
        final TokenPreprocessor processor = engine(
                PreprocessLimits.defaults().withMaxOutputTokens(12), OverflowAction.ABORT, ProvenanceDetail.NONE);
        final Run run = run(processor, "x ".repeat(11) + "F(a b)", MiniCpp.table("F(x) x"));

        assertAll(
                () -> assertThat(MiniCpp.codes(run.diagnostics())).containsExactly("AN0481"),
                () -> assertThat(run.output().text(12)).isEqualTo("b"),
                () -> assertThat(run.output().kind(12)).isSameAs(MiniCpp.VOCABULARY.errorToken()));
    }

    @Test
    @DisplayName("per-invocation overflow unwinds partial substitution state")
    void recoversInvocationOutputOverflow() {
        final PreprocessLimits limits = PreprocessLimits.defaults()
                .withMaxOutputPerInvocation(2)
                .withMaxOutputTokens(20);
        final MacroTable table = MiniCpp.table("A x x x");
        final Run abort = run(engine(limits, OverflowAction.ABORT), "A tail", table);
        final Run continued = run(engine(limits, OverflowAction.CONTINUE), "A tail", table);

        assertAll(
                () -> assertThat(diagnosticMarks(abort)).containsExactly("AN0482@0..1"),
                () -> assertThat(abort.output().report().budgetExhausted()).isTrue(),
                () -> assertThat(MiniCpp.spellings(abort.output())).isEqualTo("A"),
                () -> assertThat(diagnosticMarks(continued)).containsExactly("AN0482@0..1"),
                () -> assertThat(continued.output().report().budgetExhausted()).isFalse(),
                () -> assertThat(MiniCpp.spellings(continued.output())).isEqualTo("A tail"),
                () -> assertThat(continued.output().kind(0)).isSameAs(MiniCpp.VOCABULARY.errorToken()));
    }

    @Test
    @DisplayName("continuation recovers cascading invocation output overflow")
    void recoversCascadingInvocationOutputOverflow() {
        final PreprocessLimits limits = PreprocessLimits.defaults()
                .withMaxOutputPerInvocation(3)
                .withMaxOutputTokens(30);
        final TokenPreprocessor processor = engine(limits, OverflowAction.CONTINUE);
        final MacroTable table = MiniCpp.table("O(x) x", "I 1 2 3 4");

        assertThatCode(() -> run(processor, "O(a b c I) z", table)).doesNotThrowAnyException();
        final Run run = run(processor, "O(a b c I) z", table);

        assertAll(
                () -> assertThat(MiniCpp.codes(run.diagnostics())).containsExactly("AN0482", "AN0482"),
                () -> assertThat(run.output().kind(0)).isSameAs(MiniCpp.VOCABULARY.errorToken()));
    }

    @Test
    @DisplayName("recovery emission releases collected rows before a parent output overflow")
    void releasesArityRecoveryRowsBeforeParentOverflow() {
        final PreprocessLimits limits = PreprocessLimits.defaults()
                .withMaxOutputPerInvocation(1)
                .withMaxOutputTokens(40);
        final Run run = run(engine(limits, OverflowAction.CONTINUE),
                "ID(a F(1,2,3,4,5,6,7,8,9,10)) ".repeat(10),
                MiniCpp.table("ID(x) x", "F(x) x"));

        assertAll(
                () -> assertThat(MiniCpp.codes(run.diagnostics()))
                        .containsExactlyElementsOf(repeatedCodes("AN0442", "AN0482", 10)),
                () -> assertThat(run.output().report().budgetExhausted()).isFalse(),
                () -> assertThat(MiniCpp.spellings(run.output())).contains("ID(a F(1,2,3,4,5,6,7,8,9,10))"));
    }

    @Test
    @DisplayName("invocation limits count final substitution rows exactly once")
    void countsInvocationOutputWithoutIntermediateCopies() {
        final Run identity = run(engine(PreprocessLimits.defaults()
                .withMaxOutputPerInvocation(4), OverflowAction.ABORT),
                "ID(a b c)", MiniCpp.table("ID(x) x"));
        final Run pasted = run(engine(PreprocessLimits.defaults()
                .withMaxOutputPerInvocation(2), OverflowAction.ABORT),
                "K(a,b)", MiniCpp.table("K(x,y) x ## y"));
        final Run placemarkers = run(engine(PreprocessLimits.defaults()
                .withMaxOutputPerInvocation(1), OverflowAction.ABORT),
                "P(,,,) z", MiniCpp.table("P(a,b,c,d) a ## b c ## d"));

        assertAll(
                () -> assertThat(MiniCpp.spellings(identity.output())).isEqualTo("a b c"),
                () -> assertThat(MiniCpp.codes(identity.diagnostics())).isEmpty(),
                () -> assertThat(MiniCpp.spellings(pasted.output())).isEqualTo("ab"),
                () -> assertThat(MiniCpp.codes(pasted.diagnostics())).isEmpty(),
                () -> assertThat(MiniCpp.spellings(placemarkers.output())).isEqualTo("z"),
                () -> assertThat(MiniCpp.codes(placemarkers.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("substitution reports its invocation limit before temporary rows reach the live-row limit")
    void boundsSubstitutionBeforeLiveRows() {
        final PreprocessLimits limits = PreprocessLimits.defaults()
                .withMaxOutputTokens(18)
                .withMaxOutputPerInvocation(10);
        final Run run = run(engine(limits, OverflowAction.ABORT), "M(a)",
                MiniCpp.table("M(x) " + "x ".repeat(17)));

        assertAll(
                () -> assertThat(MiniCpp.codes(run.diagnostics())).containsExactly("AN0482"),
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("M(a)"));
    }

    @Test
    @DisplayName("invocation output limits win before the live-row limit and continue scanning")
    void boundsSubstitutionBeforeLiveRowsOnTheFirstOverLimitItem() {
        final PreprocessLimits limits = PreprocessLimits.defaults()
                .withMaxOutputTokens(18)
                .withMaxOutputPerInvocation(10);
        final Run run = run(engine(limits, OverflowAction.CONTINUE), "M(a) z",
                MiniCpp.table("M(x) " + "x ".repeat(17)));

        assertAll(
                () -> assertThat(MiniCpp.codes(run.diagnostics())).containsExactly("AN0482"),
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("M(a) z"),
                () -> assertThat(run.output().report().budgetExhausted()).isFalse());
    }

    @Test
    @DisplayName("one valid argument does not consume the live-row limit twice")
    void doesNotDoubleCountCollectedArguments() {
        final PreprocessLimits limits = PreprocessLimits.defaults().withMaxOutputTokens(10);
        final Run run = run(engine(limits, OverflowAction.ABORT), "F(a b c d e f)", MiniCpp.table("F(x) x"));

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("a b c d e f"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty(),
                () -> assertThat(run.output().report().budgetExhausted()).isFalse());
    }

    @Test
    @DisplayName("non-canonical invocation whitespace retains the complete call site")
    void retainsCallSiteAcrossInvocationWhitespace() {
        final MiniCpp.Run run = MiniCpp.run("F(a,  b)", MiniCpp.table("F(x) x"));

        assertAll(
                () -> assertThat(diagnosticMarks(run)).containsExactly("AN0442@0..8"),
                () -> assertThat(run.output().location(0)).isEqualTo(run.root().span(0, 8)),
                () -> assertThat(run.output().text(0)).isEqualTo("F(a,  b)"));
    }

    @Test
    @DisplayName("a scratch failure closes an emptied flattened group without throwing")
    void closesEmptyFlattenedGroupAfterScratchFailure() {
        final SourceMap sources = SourceMap.create(SourceLimits.defaults().withMaxTotalLength(25));
        final TokenPreprocessor processor = engine(
                PreprocessLimits.defaults().withMaxSteps(2), OverflowAction.ABORT, ProvenanceDetail.FLATTENED);

        assertThatCode(() -> run(processor, sources, "C(a,b) ID(ID(x))",
                MiniCpp.table("C(x,y) x ## y", "ID(x) x")))
                .doesNotThrowAnyException();
    }

    @Test
    @DisplayName("an unsealable scratch unit cannot leave dead spelling references")
    void discardsScratchRowsWhenSealingFails() {
        final SourceMap sources = SourceMap.create(SourceLimits.defaults().withMaxUnits(2));
        final TokenPreprocessor processor = engine(
                PreprocessLimits.defaults(), OverflowAction.ABORT, ProvenanceDetail.NONE);
        final Run run = run(processor, sources, "C(a,b) z \"oops", MiniCpp.table("C(x,y) x ## y"));

        assertAll(
                () -> assertThat(MiniCpp.codes(run.diagnostics())).contains("AN0010", "AN0101"),
                () -> assertThat(run.output().diagnostics()).isEmpty(),
                () -> assertThat(run.output().size()).isEqualTo(1),
                () -> assertThat(run.output().text(0)).isEmpty(),
                () -> assertThat(MiniCpp.spellings(run.output())).isEmpty());
    }

    @Test
    @DisplayName("step-limit errors retain the complete compacted invocation spelling")
    void retainsCompleteInvocationSpellingAtStepLimit() {
        final TokenPreprocessor processor = engine(
                PreprocessLimits.defaults().withMaxSteps(1), OverflowAction.ABORT);
        final Run run = run(processor, "X ID(a b c) z", MiniCpp.table("X x", "ID(x) x"));

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("x ID(a b c)"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).containsExactly("AN0480"));
    }

    @Test
    @DisplayName("projected step-limit errors retain their nested invocation spelling")
    void retainsProjectedInvocationSpellingAtStepLimit() {
        final TokenPreprocessor processor = engine(
                PreprocessLimits.defaults().withMaxSteps(2).withMaxExpansionDepth(3), OverflowAction.ABORT);
        final Run run = run(processor, "ID(ID(ID(ID(x))))", MiniCpp.table("ID(x) x"));

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("ID(ID(x))"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).containsExactly("AN0480"));
    }

    @Test
    @DisplayName("nested invocation errors retain the complete consumed spelling")
    void preservesNestedInvocationErrorSpelling() {
        final TokenPreprocessor processor = engine(PreprocessLimits.defaults()
                .withMaxOutputPerInvocation(5), OverflowAction.CONTINUE);
        final Run run = run(processor, "W z", MiniCpp.table(
                "W Q(A)", "Q(x) [ x ]", "A a b c d"));

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("Q(A) z"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).containsExactly("AN0482"),
                () -> assertThat(run.output().kind(0)).isSameAs(MiniCpp.VOCABULARY.errorToken()));
    }

    @Test
    @DisplayName("depth projection follows only nested arguments that are pre-expanded")
    void doesNotProjectNestedCallsThroughDiscardedStringizedMalformedOrUnterminatedArguments() {
        final TokenPreprocessor processor = engine(
                PreprocessLimits.defaults().withMaxExpansionDepth(3), OverflowAction.ABORT);
        final Run stringized = run(processor, "F(F(a, F(F(F(b)))), c) ok", MiniCpp.table("F(x,y) x #y"));
        final Run discarded = run(processor, "H(H(a, H(H(H(b)))), c) ok", MiniCpp.table("H(x,y) x"));
        final Run arity = run(processor, "G(G(G(G(a,b)))) ok", MiniCpp.table("G(x) x"));
        final Run unterminated = run(processor, "G(A G(G(G(b)))) ok", MiniCpp.table("G(x) x", "A K(", "K(x) x"));

        assertAll(
                () -> assertThat(MiniCpp.spellings(stringized.output())).isEqualTo("a \"F(F(F(b)))\" \"c\" ok"),
                () -> assertThat(MiniCpp.codes(stringized.diagnostics())).isEmpty(),
                () -> assertThat(MiniCpp.spellings(discarded.output())).isEqualTo("a ok"),
                () -> assertThat(MiniCpp.codes(discarded.diagnostics())).isEmpty(),
                () -> assertThat(MiniCpp.spellings(arity.output())).isEqualTo("G(a,b) ok"),
                () -> assertThat(MiniCpp.codes(arity.diagnostics())).containsExactly("AN0442"),
                () -> assertThat(MiniCpp.spellings(unterminated.output())).isEqualTo("K ( G ( G ( G ( b ) ) ) ok"),
                () -> assertThat(MiniCpp.codes(unterminated.diagnostics())).containsExactly("AN0441"));
    }

    @Test
    @DisplayName("depth shortcut continuation retains each enclosing replacement")
    void preservesEnclosingReplacementsThroughDepthShortcut() {
        final TokenPreprocessor processor = engine(
                PreprocessLimits.defaults().withMaxExpansionDepth(3), OverflowAction.CONTINUE);
        final Run run = run(processor, "W(W(W(W(a)))) ok", MiniCpp.table("W(x) [x]"));

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("[ [ [ W(a) ] ] ] ok"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).containsExactly("AN0483"));
    }

    @Test
    @DisplayName("depth overflow aborts or recovers according to policy")
    void enforcesExpansionDepth() {
        final MacroTable chain = MiniCpp.table("A B", "B C", "C D", "D done");
        final Run abort = run(engine(
                PreprocessLimits.defaults().withMaxExpansionDepth(3), OverflowAction.ABORT), "A", chain);
        final Run continued = run(engine(
                PreprocessLimits.defaults().withMaxExpansionDepth(3), OverflowAction.CONTINUE), "A tail", chain);

        assertAll(
                () -> assertThat(diagnosticMarks(abort)).containsExactly("AN0483@0..1"),
                () -> assertThat(abort.output().report().budgetExhausted()).isTrue(),
                () -> assertThat(abort.output().kind(0)).isSameAs(MiniCpp.VOCABULARY.errorToken()),
                () -> assertThat(diagnosticMarks(continued)).containsExactly("AN0483@0..1"),
                () -> assertThat(continued.output().report().budgetExhausted()).isFalse(),
                () -> assertThat(MiniCpp.spellings(continued.output())).isEqualTo("D tail"));
    }

    @Test
    @DisplayName("depth continuation retains the nested overflowing invocation")
    void retainsNestedInvocationOnDepthContinuation() {
        final TokenPreprocessor processor = engine(
                PreprocessLimits.defaults().withMaxExpansionDepth(3), OverflowAction.CONTINUE);
        final Run run = run(processor, "P(P(P(P(a,),),),) z", MiniCpp.table("P(x,y) x"));

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("P(a,) z"),
                () -> assertThat(diagnosticMarks(run)).containsExactly("AN0483@6..11"),
                () -> assertThat(run.output().kind(0)).isSameAs(MiniCpp.VOCABULARY.errorToken()));
    }

    @Test
    @DisplayName("depth shortcut preserves the nested overflowing invocation")
    void preservesNestedInvocationThroughDepthShortcut() {
        final TokenPreprocessor processor = engine(
                PreprocessLimits.defaults().withMaxExpansionDepth(3), OverflowAction.CONTINUE);
        final Run run = run(processor, "ID(ID(ID(ID(a)))) z", MiniCpp.table("ID(x) x"));

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("ID(a) z"),
                () -> assertThat(diagnosticMarks(run)).containsExactly("AN0483@9..14"),
                () -> assertThat(run.output().kind(0)).isSameAs(MiniCpp.VOCABULARY.errorToken()));
    }

    @Test
    @DisplayName("empty expansions carry physical line-start flags")
    void carriesPrefixFlagsAcrossEmptyExpansion() {
        final MiniCpp.Run run = MiniCpp.run("a\nE b", MiniCpp.table("E"));
        final ExpandedTokens output = run.output();

        assertAll(
                () -> assertThat(MiniCpp.spellings(output)).isEqualTo("a b"),
                () -> assertThat(output.flags(1) & TokenFlags.PRECEDED_BY_NEWLINE).isNotZero(),
                () -> assertThat(output.flags(1) & TokenFlags.AT_LINE_START).isNotZero());
    }

    @Test
    @DisplayName("root lexer diagnostics follow consumed tokens to final output")
    void attributesRootLexerDiagnosticsOnce() {
        final MiniCpp.Run unused = MiniCpp.run(
                "IGN(\"oops\n) z", MiniCpp.table("IGN(x)"));
        final MiniCpp.Run twice = MiniCpp.run(
                "TWICE(\"oops\n)", MiniCpp.table("TWICE(x) x x"));
        final MiniCpp.Run empty = MiniCpp.run(
                "IGN(\"oops\n)", MiniCpp.table("IGN(x)"));

        assertAll(
                () -> assertThat(unused.output().diagnostics()).hasSize(1),
                () -> assertThat(MiniCpp.codes(unused.diagnostics())).isEmpty(),
                () -> assertThat(twice.output().diagnostics()).hasSize(1),
                () -> assertThat(MiniCpp.codes(twice.diagnostics())).isEmpty(),
                () -> assertThat(empty.output().diagnostics()).isEmpty(),
                () -> assertThat(MiniCpp.codes(empty.diagnostics())).containsExactly("AN0101"));
    }

    @Test
    @DisplayName("foreign macro bodies are materialized in the active lineage")
    void materializesForeignDefinitionBodies() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit firstRoot = sources.addRoot(SourceText.of("first.c", "X"));
        final SourceUnit secondRoot = sources.addRoot(SourceText.of("second.c", "X"));
        final MacroTable table = MiniCpp.table("X foreign body");
        final Diagnostics firstDiagnostics = Diagnostics.create();
        final Diagnostics secondDiagnostics = Diagnostics.create();

        final ExpandedTokens first = MiniCpp.engine().run(
                PreprocessRequest.of(firstRoot, firstDiagnostics), table);
        final ExpandedTokens second = MiniCpp.engine().run(
                PreprocessRequest.of(secondRoot, secondDiagnostics), table);

        assertAll(
                () -> assertThat(MiniCpp.spellings(first)).isEqualTo("foreign body"),
                () -> assertThat(MiniCpp.spellings(second)).isEqualTo("foreign body"),
                () -> assertThat(first.sources().findUnit(first.location(0).unit()).name())
                        .isEqualTo("<X expansion>"),
                () -> assertThat(first.sources().spelling(first.location(0)).unit())
                        .isEqualTo(second.sources().spelling(second.location(0)).unit()),
                () -> assertThat(first.sources().isInDefinitionBody(first.location(0))).isTrue(),
                () -> assertThat(firstDiagnostics.snapshot().all()).isEmpty(),
                () -> assertThat(secondDiagnostics.snapshot().all()).isEmpty());
    }

    @Test
    @DisplayName("invalid predefined definitions are reported once and then stay ordinary")
    void rejectsInvalidPredefinedDefinitionOnce() {
        final MiniCpp.Run run = MiniCpp.run(
                "BAD(1) BAD(2)", MiniCpp.table("BAD(x) # nope"));

        final Diagnostic diagnostic = run.diagnostics().snapshot().all().getFirst();
        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output()))
                        .isEqualTo("BAD ( 1 ) BAD ( 2 )"),
                () -> assertThat(diagnosticMarks(run)).containsExactly("AN0444@0..3"),
                () -> assertThat(diagnostic.anchorSpan().unit()).isEqualTo(run.root().id()),
                () -> assertThat(diagnostic.notes()).singleElement().satisfies(note ->
                        assertThat(note.message().toPlainString()).isEqualTo("in definition of macro BAD")),
                () -> assertThat(run.output().report().steps()).isZero());
    }

    @Test
    @DisplayName("run rejects stale roots and finished diagnostics")
    void validatesRunCollaborators() {
        final SourceMap sources = SourceMap.create();
        final ResourceId resource = ResourceId.parse("mem:/main.c");
        final SourceUnit stale = sources.addRoot(SourceText.of("main.c", "a"), resource);
        sources.addRoot(SourceText.of("main.c", "b"), resource);
        sources.sweep(unit -> true);
        final Diagnostics finished = Diagnostics.create();
        finished.finish();
        final SourceUnit live = SourceMap.create().addRoot(SourceText.of("live.c", "a"));

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> MiniCpp.engine().run(
                        PreprocessRequest.of(stale, Diagnostics.create()))),
                () -> assertThatIllegalStateException().isThrownBy(() -> MiniCpp.engine().run(
                        PreprocessRequest.of(live, finished))));
    }

    @Test
    @Timeout(60)
    @DisplayName("already cancelled requests fail before the lexer runs")
    void observesInitialCancellation() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "a"));
        final CancellationSource cancellation = CancellationSource.create();
        cancellation.cancel();
        final PreprocessRequest request = PreprocessRequest.of(root, Diagnostics.create())
                .withCancellation(cancellation.token());

        assertThrows(de.splatgames.aether.nodes.control.CancelledException.class,
                () -> MiniCpp.engine().run(request));
    }

    /**
     * Creates a fixture engine with custom replacement SPIs.
     *
     * @param stringize stringize rule, or {@code null} to disable stringizing
     * @param paste paste rule
     * @return configured engine
     */
    @NotNull
    private static TokenPreprocessor customEngine(@Nullable final StringizeRule stringize,
            @NotNull final PasteRule paste) {
        return TokenPreprocessor.builder(MiniCpp.VOCABULARY, MiniCpp.LEXER)
                .identifiers(KindSet.of(MiniCpp.KINDS.kind(MiniCpp.Kind.IDENT)))
                .parentheses(new BracketPair(
                        MiniCpp.KINDS.kind(MiniCpp.Kind.L_PAREN),
                        MiniCpp.KINDS.kind(MiniCpp.Kind.R_PAREN)))
                .operators(
                        stringize == null ? null : MiniCpp.KINDS.kind(MiniCpp.Kind.HASH),
                        MiniCpp.KINDS.kind(MiniCpp.Kind.HASH_HASH),
                        MiniCpp.KINDS.kind(MiniCpp.Kind.COMMA))
                .stringize(stringize)
                .paste(paste)
                .build();
    }

    /**
     * Creates the fixture engine with alternate limits and overflow handling.
     *
     * @param limits finite preprocessing limits
     * @param overflow overflow handling
     * @return configured engine
     */
    @NotNull
    private static TokenPreprocessor engine(@NotNull final PreprocessLimits limits,
            @NotNull final OverflowAction overflow) {
        return engine(limits, overflow, ProvenanceDetail.FULL);
    }

    /**
     * Creates the fixture engine with alternate limits, overflow handling, and provenance detail.
     *
     * @param limits finite preprocessing limits
     * @param overflow overflow handling
     * @param detail requested provenance detail
     * @return configured engine
     */
    @NotNull
    private static TokenPreprocessor engine(@NotNull final PreprocessLimits limits,
            @NotNull final OverflowAction overflow,
            @NotNull final ProvenanceDetail detail) {
        return TokenPreprocessor.builder(MiniCpp.VOCABULARY, MiniCpp.LEXER)
                .identifiers(KindSet.of(MiniCpp.KINDS.kind(MiniCpp.Kind.IDENT)))
                .parentheses(new BracketPair(
                        MiniCpp.KINDS.kind(MiniCpp.Kind.L_PAREN),
                        MiniCpp.KINDS.kind(MiniCpp.Kind.R_PAREN)))
                .operators(MiniCpp.KINDS.kind(MiniCpp.Kind.HASH), MiniCpp.KINDS.kind(MiniCpp.Kind.HASH_HASH),
                        MiniCpp.KINDS.kind(MiniCpp.Kind.COMMA))
                .paste(PasteRule.relex(MiniCpp.LEXER, MiniCpp.VOCABULARY))
                .stringize(StringizeRule.cStyle(KindSet.of(
                        MiniCpp.KINDS.kind(MiniCpp.Kind.STRING), MiniCpp.KINDS.kind(MiniCpp.Kind.CHAR))))
                .limits(limits)
                .overflow(overflow)
                .detail(detail)
                .build();
    }

    /**
     * Runs one explicit engine.
     *
     * @param engine configured token processor
     * @param source root text
     * @param table predefined macros
     * @return root, diagnostics, and output
     */
    @NotNull
    private static Run run(@NotNull final TokenPreprocessor engine,
            @NotNull final String source,
            @NotNull final MacroTable table) {
        return run(engine, SourceMap.create(), source, table);
    }

    /**
     * Runs one explicit engine in a supplied source-map lineage.
     *
     * @param engine configured token processor
     * @param sources source-map lineage with optional finite limits
     * @param source root text
     * @param table predefined macros
     * @return root, diagnostics, and output
     */
    @NotNull
    private static Run run(@NotNull final TokenPreprocessor engine,
            @NotNull final SourceMap sources,
            @NotNull final String source,
            @NotNull final MacroTable table) {
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", source));
        final Diagnostics diagnostics = Diagnostics.create();
        final ExpandedTokens output = engine.run(PreprocessRequest.of(root, diagnostics), table);
        return new Run(root, diagnostics, output);
    }

    /**
     * Returns diagnostic identifiers with primary source ranges.
     *
     * @param run completed fixture run
     * @return ordered literal diagnostic markers
     */
    @NotNull
    private static List<String> diagnosticMarks(@NotNull final MiniCpp.Run run) {
        return diagnosticMarks(new Run(run.root(), run.diagnostics(), run.output()));
    }

    /**
     * Returns diagnostic identifiers with primary source ranges.
     *
     * @param run completed explicit-engine run
     * @return ordered literal diagnostic markers
     */
    @NotNull
    private static List<String> diagnosticMarks(@NotNull final Run run) {
        final ArrayList<String> result = new ArrayList<>();
        for (final Diagnostic diagnostic : run.diagnostics().snapshot().all()) {
            result.add(diagnostic.code().id() + '@' + diagnostic.anchorSpan().start()
                    + ".." + diagnostic.anchorSpan().end());
        }
        return List.copyOf(result);
    }

    /**
     * Repeats one diagnostic-code pair in invocation order.
     *
     * @param first first code in each pair
     * @param second second code in each pair
     * @param count number of pairs
     * @return immutable repeated code sequence
     */
    @NotNull
    private static List<String> repeatedCodes(@NotNull final String first,
            @NotNull final String second,
            final int count) {
        final ArrayList<String> result = new ArrayList<>(count * 2);
        for (int index = 0; index < count; index++) {
            result.add(first);
            result.add(second);
        }
        return List.copyOf(result);
    }

    /**
     * Holds one explicit-engine fixture run.
     *
     * @param root root source
     * @param diagnostics run diagnostics
     * @param output expanded output
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Run(@NotNull SourceUnit root,
            @NotNull Diagnostics diagnostics,
            @NotNull ExpandedTokens output) {
    }
}
