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

package de.splatgames.aether.nodes.preprocess.directive.internal;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.preprocess.PreprocessCodes;
import de.splatgames.aether.nodes.preprocess.PreprocessLimits;
import de.splatgames.aether.nodes.preprocess.directive.Condition;
import de.splatgames.aether.nodes.preprocess.directive.ConditionalKeywords;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveLine;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the conditional state machine's transitions, diagnostics, frames, limits, ranges, and misuse checks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConditionalStackTest {

    @Test
    @DisplayName("a true elif activates after a false opening branch")
    void activatesElifAfterFalseOpeningBranch() {
        final RunResult result = run("if F", "elif T", "endif");

        assertAll(
                () -> assertThat(result.activity()).containsExactly(false, true, true),
                () -> assertThat(result.ranges()).containsExactly(Span.of(0, 6, 8)),
                () -> assertThat(result.hostLog()).containsExactly("evaluate@0", "evaluate@8"),
                () -> assertThat(result.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("an elif after a selected branch is not evaluated")
    void doesNotEvaluateElifAfterTakenBranch() {
        final RunResult result = run("if T", "elif I", "endif");

        assertAll(
                () -> assertThat(result.activity()).containsExactly(true, false, true),
                () -> assertThat(result.hostLog()).containsExactly("evaluate@0"),
                () -> assertThat(codes(result.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("an empty condition is diagnosed only when its result matters")
    void diagnosesOnlyEvaluatedEmptyConditions() {
        final RunResult falseThenEmpty = run("if F", "elif", "endif");
        final RunResult trueThenEmpty = run("if T", "elif", "endif");
        final RunResult emptyOpener = run("if", "endif");
        final RunResult skippedEmptyOpener = run("if F", "if", "endif", "endif");

        assertAll(
                () -> assertThat(codes(falseThenEmpty.diagnostics())).containsExactly("AN0425"),
                () -> assertThat(codes(trueThenEmpty.diagnostics())).isEmpty(),
                () -> assertThat(codes(emptyOpener.diagnostics())).containsExactly("AN0425"),
                () -> assertThat(codes(skippedEmptyOpener.diagnostics())).isEmpty(),
                () -> assertThat(skippedEmptyOpener.hostLog()).containsExactly("evaluate@0"));
    }

    @Test
    @DisplayName("each branch after else reports AN0422 against the first else")
    void reportsEveryBranchAfterFirstElse() {
        final RunResult result = run("if T", "else", "else", "else", "endif");
        final Diagnostic first = result.diagnostics().get(0);
        final Diagnostic second = result.diagnostics().get(1);

        assertAll(
                () -> assertThat(codes(result.diagnostics())).containsExactly("AN0422", "AN0422"),
                () -> assertThat(first.anchor().span()).isEqualTo(Span.of(0, 17, 21)),
                () -> assertThat(second.anchor().span()).isEqualTo(Span.of(0, 25, 29)),
                () -> assertThat(first.labels().get(1).span()).isEqualTo(Span.of(0, 9, 13)),
                () -> assertThat(second.labels().get(1).span()).isEqualTo(Span.of(0, 9, 13)),
                () -> assertThat(first.labels().get(1).message().toPlainString())
                        .isEqualTo("the first else is here"));
    }

    @Test
    @DisplayName("else after else is reported inside a skipped group without evaluating its opener")
    void reportsElseAfterElseInSkippedGroup() {
        final RunResult result = run("if F", "if T", "else", "else", "endif", "endif");

        assertAll(
                () -> assertThat(codes(result.diagnostics())).containsExactly("AN0422"),
                () -> assertThat(result.hostLog()).containsExactly("evaluate@0"),
                () -> assertThat(result.diagnostics().get(0).labels().get(1).span())
                        .isEqualTo(Span.of(0, 17, 21)));
    }

    @Test
    @DisplayName("stray branches and terminators report AN0421 without corrupting later groups")
    void reportsStrayConditionalsWithoutChangingState() {
        final RunResult result = run("else", "elif T", "endif", "if T", "endif");

        assertAll(
                () -> assertThat(codes(result.diagnostics()))
                        .containsExactly("AN0421", "AN0421", "AN0421"),
                () -> assertThat(result.activity()).containsExactly(true, true, true, true, true),
                () -> assertThat(result.hostLog()).containsExactly("evaluate@27"),
                () -> assertThat(result.depth()).isZero(),
                () -> assertThat(result.frameDepth()).isZero());
    }

    @Test
    @DisplayName("unterminated groups are reported outermost first at the input end")
    void reportsUnterminatedGroupsOutermostFirst() {
        final RunResult result = run("if F", "if T");
        final Diagnostic outer = result.diagnostics().get(0);
        final Diagnostic inner = result.diagnostics().get(1);

        assertAll(
                () -> assertThat(codes(result.diagnostics())).containsExactly("AN0423", "AN0423"),
                () -> assertThat(outer.anchor().span()).isEqualTo(Span.of(0, 1, 3)),
                () -> assertThat(inner.anchor().span()).isEqualTo(Span.of(0, 9, 11)),
                () -> assertThat(outer.labels().get(1).span()).isEqualTo(Span.of(0, 16, 16)),
                () -> assertThat(inner.labels().get(1).span()).isEqualTo(Span.of(0, 16, 16)),
                () -> assertThat(outer.labels().get(1).message().toPlainString()).isEqualTo("input ends here"));
    }

    @Test
    @DisplayName("conditional groups cannot be closed across source-unit frames")
    void keepsConditionalGroupsWithinTheirFrames() {
        final SourceMap firstMap = SourceMap.create();
        final SourceUnit firstRoot = firstMap.addRoot(SourceText.of("root", "#endif\n"));
        final SourceUnit firstInclude = firstMap.addRoot(SourceText.of("include", "#if T\n"));
        final Diagnostics firstDiagnostics = Diagnostics.create();
        final ConditionalStack firstStack = stack(PreprocessLimits.defaults(), firstDiagnostics);
        final RecordingHost firstHost = new RecordingHost(firstDiagnostics);
        firstStack.enterUnit(firstRoot);
        firstStack.enterUnit(firstInclude);
        apply(firstStack, firstHost, directiveLine(firstInclude, 0, 5), 6);
        firstStack.exitUnit();
        apply(firstStack, firstHost, directiveLine(firstRoot, 0, 6), 7);
        firstStack.exitUnit();

        final SourceMap secondMap = SourceMap.create();
        final SourceUnit secondRoot = secondMap.addRoot(SourceText.of("root", "#if T\n#endif\n"));
        final SourceUnit secondInclude = secondMap.addRoot(SourceText.of("include", "#endif\n"));
        final Diagnostics secondDiagnostics = Diagnostics.create();
        final ConditionalStack secondStack = stack(PreprocessLimits.defaults(), secondDiagnostics);
        final RecordingHost secondHost = new RecordingHost(secondDiagnostics);
        secondStack.enterUnit(secondRoot);
        apply(secondStack, secondHost, directiveLine(secondRoot, 0, 5), 6);
        secondStack.enterUnit(secondInclude);
        apply(secondStack, secondHost, directiveLine(secondInclude, 0, 6), 7);
        secondStack.exitUnit();
        apply(secondStack, secondHost, directiveLine(secondRoot, 6, 12), 13);
        secondStack.exitUnit();

        assertAll(
                () -> assertThat(codes(firstDiagnostics.finish())).containsExactly("AN0423", "AN0421"),
                () -> assertThat(codes(secondDiagnostics.finish())).containsExactly("AN0421"),
                () -> assertThat(secondStack.depth()).isZero());
    }

    @Test
    @DisplayName("nesting overflow is reported once and both overflow regions rebalance")
    void reportsNestingOverflowOnceAndRebalances() {
        final ArrayList<String> directives = new ArrayList<>(2_052);
        for (int round = 0; round < 2; round++) {
            for (int depth = 0; depth < 513; depth++) {
                directives.add("if T");
            }
            for (int depth = 0; depth < 513; depth++) {
                directives.add("endif");
            }
        }

        final RunResult result = run(PreprocessLimits.defaults(), directives);

        assertAll(
                () -> assertThat(codes(result.diagnostics())).containsExactly("AN0424"),
                () -> assertThat(result.activity().get(512)).isFalse(),
                () -> assertThat(result.activity().get(513)).isTrue(),
                () -> assertThat(result.activity().get(1_538)).isFalse(),
                () -> assertThat(result.activity().get(1_539)).isTrue(),
                () -> assertThat(result.hostLog()).hasSize(1_024),
                () -> assertThat(result.depth()).isZero(),
                () -> assertThat(result.frameDepth()).isZero(),
                () -> assertThat(result.innermostOpener()).isNull());
    }

    @Test
    @DisplayName("overflow ignores branches and records one inactive range when entered from active text")
    void overflowIgnoresBranchesAndRecordsActiveParentRange() {
        final PreprocessLimits limits = PreprocessLimits.defaults().withMaxConditionalNesting(1);
        final RunResult result = run(limits, List.of("if T", "if T", "else", "elif T", "endif", "endif"));

        assertAll(
                () -> assertThat(codes(result.diagnostics())).containsExactly("AN0424"),
                () -> assertThat(result.activity()).containsExactly(true, false, false, false, true, true),
                () -> assertThat(result.hostLog()).containsExactly("evaluate@0"),
                () -> assertThat(result.ranges()).containsExactly(Span.of(0, 14, 34)));
    }

    @Test
    @DisplayName("overflow entered from skipped text does not add a nested inactive range")
    void overflowFromSkippedTextDoesNotAddRange() {
        final PreprocessLimits limits = PreprocessLimits.defaults().withMaxConditionalNesting(1);
        final RunResult result = run(limits, List.of("if F", "if T", "endif", "endif"));

        assertAll(
                () -> assertThat(codes(result.diagnostics())).containsExactly("AN0424"),
                () -> assertThat(result.hostLog()).containsExactly("evaluate@0"),
                () -> assertThat(result.ranges()).containsExactly(Span.of(0, 6, 25)));
    }

    @Test
    @DisplayName("unterminated overflow reports after regular groups and closes its range")
    void reportsUnterminatedOverflowAfterRegularGroups() {
        final PreprocessLimits limits = PreprocessLimits.defaults().withMaxConditionalNesting(1);
        final RunResult result = run(limits, List.of("if T", "if T"));

        assertAll(
                () -> assertThat(codes(result.diagnostics()))
                        .containsExactly("AN0424", "AN0423", "AN0423"),
                () -> assertThat(result.diagnostics().get(1).anchor().span()).isEqualTo(Span.of(0, 1, 3)),
                () -> assertThat(result.diagnostics().get(2).anchor().span()).isEqualTo(Span.of(0, 9, 11)),
                () -> assertThat(result.ranges()).containsExactly(Span.of(0, 14, 16)));
    }

    @Test
    @DisplayName("limit one makes a true overflowed inner group inactive until its endif")
    void limitOneSkipsTrueOverflowedGroup() {
        final PreprocessLimits limits = PreprocessLimits.defaults().withMaxConditionalNesting(1);
        final RunResult result = run(limits, List.of("if T", "if T", "endif", "endif"));

        assertThat(result.activity()).containsExactly(true, false, true, true);
    }

    @Test
    @DisplayName("apply marks every nesting-overflow directive as unexecuted")
    void applyMarksNestingOverflowDirectivesAsUnexecuted() {
        final PreprocessLimits limitOne = PreprocessLimits.defaults().withMaxConditionalNesting(1);
        final RunResult nested = run("if F", "if T", "else", "endif", "endif");
        final RunResult strays = run("elif T", "else", "endif");
        final RunResult overflow = run(limitOne, List.of("if T", "if T", "else", "endif", "endif"));

        assertAll(
                () -> assertThat(nested.executed()).containsExactly(true, false, false, false, true),
                () -> assertThat(strays.executed()).containsExactly(true, true, true),
                () -> assertThat(overflow.executed()).containsExactly(true, false, false, false, true));
    }

    @Test
    @DisplayName("overflow state retains its first opener after further overflowing openers")
    void retainsFirstOverflowingOpenerUntilOverflowBalances() {
        final PreprocessLimits limits = PreprocessLimits.defaults().withMaxConditionalNesting(1);
        final SourceUnit unit = SourceUnit.standalone(SourceText.of(
                "test", "#if T\n#if T\n#if T\n#ifdef D\n"));
        final Diagnostics diagnostics = Diagnostics.create();
        final ConditionalStack stack = stack(limits, diagnostics);
        final RecordingHost host = new RecordingHost(diagnostics);
        stack.enterUnit(unit);
        apply(stack, host, directiveLine(unit, 0, 5), 6);
        apply(stack, host, directiveLine(unit, 6, 11), 12);
        apply(stack, host, directiveLine(unit, 12, 17), 18);
        apply(stack, host, directiveLine(unit, 18, 26), 27);

        assertAll(
                () -> assertThat(stack.depth()).isEqualTo(4),
                () -> assertThat(stack.innermostOpener()).isEqualTo(Span.of(0, 7, 9)));

        stack.exitUnit();
        diagnostics.finish();
    }

    @Test
    @DisplayName("invalid defined conditions stay false when negated")
    void invalidDefinedConditionIsNotNegated() {
        final RunResult invalid = run("ifndef I", "endif");
        final RunResult undefined = run("ifndef U", "endif");
        final RunResult defined = run("ifndef D", "endif");

        assertAll(
                () -> assertThat(invalid.activity()).containsExactly(false, true),
                () -> assertThat(codes(invalid.diagnostics())).containsExactly("AN0426"),
                () -> assertThat(undefined.activity()).containsExactly(true, true),
                () -> assertThat(defined.activity()).containsExactly(false, true));
    }

    @Test
    @DisplayName("a null host condition is rejected with the condition parameter name")
    void rejectsNullHostCondition() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("test", "#if T\n"));
        final Diagnostics diagnostics = Diagnostics.create();
        final ConditionalStack stack = stack(PreprocessLimits.defaults(), diagnostics);
        stack.enterUnit(unit);
        final NullHost host = new NullHost(diagnostics);

        assertThatNullPointerException()
                .isThrownBy(() -> apply(stack, host, directiveLine(unit, 0, 5), 6))
                .withMessage("condition");
        diagnostics.finish();
    }

    @Test
    @DisplayName("host callbacks see active state and cannot re-enter apply")
    void hostStateIsActiveAndApplyCannotBeReentered() {
        final RunResult state = run("if F", "elif T", "endif");

        final SourceUnit unit = SourceUnit.standalone(SourceText.of("test", "#if T\n"));
        final Diagnostics diagnostics = Diagnostics.create();
        final ConditionalStack stack = stack(PreprocessLimits.defaults(), diagnostics);
        final ReentrantHost host = new ReentrantHost(diagnostics, stack, 6);
        stack.enterUnit(unit);

        assertAll(
                () -> assertThat(state.hostState()).containsExactly(
                        "active=true depth=0 opener=null",
                        "active=true depth=1 opener=#0:1..3"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> apply(stack, host, directiveLine(unit, 0, 5), 6))
                        .withMessageContaining("re-entered"));
        diagnostics.finish();
    }

    @Test
    @DisplayName("host callbacks cannot enter or exit source-unit frames")
    void hostCallbacksCannotChangeFrames() {
        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> invokeFrameOperationFromHost(false))
                        .withMessageContaining("host callback"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> invokeFrameOperationFromHost(true))
                        .withMessageContaining("host callback"));
    }

    @Test
    @DisplayName("empty inactive intervals are not recorded")
    void doesNotRecordEmptyInactiveRanges() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("test", "#if F\n#endif\n"));
        final Diagnostics diagnostics = Diagnostics.create();
        final ConditionalStack stack = stack(PreprocessLimits.defaults(), diagnostics);
        final RecordingHost host = new RecordingHost(diagnostics);
        stack.enterUnit(unit);
        host.attach(stack);
        apply(stack, host, directiveLine(unit, 0, 5), 6);
        apply(stack, host, directiveLine(unit, 6, 12), 13);
        stack.exitUnit();

        assertThat(stack.inactiveRanges()).isEmpty();
        diagnostics.finish();
    }

    @Test
    @DisplayName("a final false opener without a terminator records no empty range")
    void finalDirectiveMayResumeAtUnitLength() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("test", "#if F"));
        final Diagnostics diagnostics = Diagnostics.create();
        final ConditionalStack stack = stack(PreprocessLimits.defaults(), diagnostics);
        final RecordingHost host = new RecordingHost(diagnostics);
        stack.enterUnit(unit);
        apply(stack, host, directiveLine(unit, 0, 5), 5);
        stack.exitUnit();

        assertAll(
                () -> assertThat(stack.inactiveRanges()).isEmpty(),
                () -> assertThat(codes(diagnostics.finish())).containsExactly("AN0423"));
    }

    @Test
    @DisplayName("extra else and endif arguments reach the host only after structural validation")
    void delegatesOnlyStructurallyValidExtraArguments() {
        final RunResult result = run("if T", "else x", "else y", "endif z");

        assertAll(
                () -> assertThat(codes(result.diagnostics())).containsExactly("AN0422"),
                () -> assertThat(result.hostLog())
                        .containsExactly("evaluate@0", "extra@8", "extra@28"));
    }

    @Test
    @DisplayName("construction classification and frame operations reject null or absent state")
    void rejectsNullAndMissingState() {
        final Diagnostics diagnostics = Diagnostics.create();
        final ConditionalStack stack = stack(PreprocessLimits.defaults(), diagnostics);
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("test", "#if T\n"));
        final RecordingHost host = new RecordingHost(diagnostics);
        final DirectiveLine line = directiveLine(unit, 0, 5);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ConditionalStack(
                                null, PreprocessLimits.defaults(), diagnostics))
                        .withMessage("keywords"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ConditionalStack(ConditionalKeywords.c(), null, diagnostics))
                        .withMessage("limits"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ConditionalStack(
                                ConditionalKeywords.c(), PreprocessLimits.defaults(), null))
                        .withMessage("diagnostics"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> stack.classify(null))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> stack.enterUnit(null))
                        .withMessage("unit"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> apply(stack, host, line, 6))
                        .withMessageContaining("entered source unit"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(stack::exitUnit)
                        .withMessageContaining("entered source unit"));
        diagnostics.finish();
    }

    @Test
    @DisplayName("apply validates frame identity source order resume kind and spelling")
    void applyRejectsContractMisuse() {
        final SourceMap map = SourceMap.create();
        final SourceUnit unit = map.addRoot(SourceText.of("root", "#if T\n#if T\n"));
        final SourceUnit other = map.addRoot(SourceText.of("other", "#if T\n"));
        final Diagnostics diagnostics = Diagnostics.create();
        final RecordingHost host = new RecordingHost(diagnostics);

        final ConditionalStack wrongUnit = stack(PreprocessLimits.defaults(), diagnostics);
        wrongUnit.enterUnit(unit);
        assertThatIllegalStateException()
                .isThrownBy(() -> apply(wrongUnit, host, directiveLine(other, 0, 5), 6))
                .withMessageContaining("not current frame");

        final ConditionalStack badResume = stack(PreprocessLimits.defaults(), diagnostics);
        badResume.enterUnit(unit);
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> apply(badResume, host, directiveLine(unit, 0, 5), 4))
                        .withMessageContaining("resume"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> apply(badResume, host, directiveLine(unit, 0, 5), 15))
                        .withMessageContaining("resume"));

        final ConditionalStack order = stack(PreprocessLimits.defaults(), diagnostics);
        order.enterUnit(unit);
        apply(order, host, directiveLine(unit, 6, 11), 12);
        assertThatIllegalStateException()
                .isThrownBy(() -> apply(order, host, directiveLine(unit, 0, 5), 6))
                .withMessageContaining("previous resume");

        final ConditionalStack disabled = new ConditionalStack(
                ConditionalKeywords.of("if", "elif", "else", "endif"),
                PreprocessLimits.defaults(),
                diagnostics);
        disabled.enterUnit(unit);
        assertThatIllegalArgumentException()
                .isThrownBy(() -> disabled.apply(
                        ConditionalDirective.IFDEF,
                        DirectiveLine.of(unit, unit.span(0, 5), unit.span(1, 3)),
                        6,
                        host))
                .withMessageContaining("not configured");

        final ConditionalStack mismatch = stack(PreprocessLimits.defaults(), diagnostics);
        mismatch.enterUnit(unit);
        assertThatIllegalArgumentException()
                .isThrownBy(() -> mismatch.apply(
                        ConditionalDirective.ELSE,
                        directiveLine(unit, 0, 5),
                        6,
                        host))
                .withMessageContaining("does not match");

        final ConditionalStack inactive = stack(PreprocessLimits.defaults(), diagnostics);
        inactive.enterUnit(unit);
        apply(inactive, host, directiveLine(unit, 0, 5), 6);
        final SourceUnit nested = map.addRoot(SourceText.of("nested", ""));
        final RecordingHost falseHost = new RecordingHost(diagnostics, false);
        final ConditionalStack falseStack = stack(PreprocessLimits.defaults(), diagnostics);
        falseStack.enterUnit(unit);
        apply(falseStack, falseHost, directiveLine(unit, 0, 5), 6);
        assertThatIllegalStateException()
                .isThrownBy(() -> falseStack.enterUnit(nested))
                .withMessageContaining("inactive");

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> inactive.apply(null, directiveLine(unit, 6, 11), 12, host))
                        .withMessage("kind"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> inactive.apply(ConditionalDirective.IF, null, 12, host))
                        .withMessage("line"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> inactive.apply(
                                ConditionalDirective.IF, directiveLine(unit, 6, 11), 12, null))
                        .withMessage("host"));
        diagnostics.finish();
    }

    @Test
    @DisplayName("classification is exact case-sensitive and excludes disabled defined forms")
    void classificationUsesExactConfiguredNames() {
        final Diagnostics diagnostics = Diagnostics.create();
        final ConditionalStack c = stack(PreprocessLimits.defaults(), diagnostics);
        final ConditionalStack basic = new ConditionalStack(
                ConditionalKeywords.of("when", "next", "otherwise", "done"),
                PreprocessLimits.defaults(),
                diagnostics);

        assertAll(
                () -> assertThat(c.classify("if")).isSameAs(ConditionalDirective.IF),
                () -> assertThat(c.classify("IF")).isNull(),
                () -> assertThat(c.classify("elifndef")).isSameAs(ConditionalDirective.ELIFNDEF),
                () -> assertThat(basic.classify("when")).isSameAs(ConditionalDirective.IF),
                () -> assertThat(basic.classify("ifdef")).isNull(),
                () -> assertThat(basic.classify("other")).isNull());
        diagnostics.finish();
    }

    @Test
    @DisplayName("conditional diagnostics render the configured keyword spellings")
    void rendersConditionalDiagnosticMessagesWithCustomKeywords() {
        final ConditionalKeywords keywords = ConditionalKeywords.of("when", "otherwiseIf", "otherwise", "done");
        final PreprocessLimits limitOne = PreprocessLimits.defaults().withMaxConditionalNesting(1);
        final Diagnostic unmatched = run(keywords, PreprocessLimits.defaults(), List.of("done")).diagnostics().get(0);
        final Diagnostic afterElse = run(
                keywords,
                PreprocessLimits.defaults(),
                List.of("when T", "otherwise", "otherwise", "done")).diagnostics().get(0);
        final Diagnostic unterminated = run(keywords, PreprocessLimits.defaults(), List.of("when T"))
                .diagnostics()
                .get(0);
        final Diagnostic nesting = run(
                keywords,
                limitOne,
                List.of("when T", "when T", "done", "done")).diagnostics().get(0);
        final Diagnostic missing = run(keywords, PreprocessLimits.defaults(), List.of("when", "done"))
                .diagnostics()
                .get(0);

        assertAll(
                () -> assertThat(unmatched.message().toPlainString()).isEqualTo("`done` without a matching `when`"),
                () -> assertThat(afterElse.message().toPlainString()).isEqualTo("`otherwise` after `otherwise`"),
                () -> assertThat(unterminated.message().toPlainString()).isEqualTo("unterminated `when`"),
                () -> assertThat(nesting.message().toPlainString()).isEqualTo("conditional nesting too deep (limit 1)"),
                () -> assertThat(missing.message().toPlainString()).isEqualTo("`when` has no condition"));
    }

    @Test
    @DisplayName("a driver does not report an unknown directive in a skipped group")
    void skippedUnknownDirectiveIsNotReportedByDriver() {
        final Observation observation = ScriptDriver.runSkippedUnknownDirective();

        assertAll(
                () -> assertThat(observation.diagnostics()).isEmpty(),
                () -> assertThat(observation.hostLog()).containsExactly("evaluate@0"));
    }

    /**
     * Invokes an attempted frame mutation from the second condition callback.
     *
     * @param exits whether the callback attempts to exit rather than enter a frame
     */
    private static void invokeFrameOperationFromHost(final boolean exits) {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "#if F\n#elif T\n#endif\n"));
        final SourceUnit included = map.addRoot(SourceText.of("included", ""));
        final Diagnostics diagnostics = Diagnostics.create();
        final ConditionalStack stack = stack(PreprocessLimits.defaults(), diagnostics);
        final FrameReentrantHost host = new FrameReentrantHost(diagnostics, stack, included, exits);
        stack.enterUnit(root);
        try {
            apply(stack, host, directiveLine(root, 0, 5), 6);
            apply(stack, host, directiveLine(root, 6, 13), 14);
        } finally {
            if (stack.frameDepth() > 0) {
                stack.exitUnit();
            }
            if (stack.frameDepth() > 0) {
                stack.exitUnit();
            }
            diagnostics.finish();
        }
    }

    /**
     * Runs directives with default limits in one standalone source unit.
     *
     * @param directives directive text after the introducer, without terminators
     * @return the complete state-machine observation
     */
    @NotNull
    private static RunResult run(@NotNull final String... directives) {
        return run(PreprocessLimits.defaults(), Arrays.asList(directives));
    }

    /**
     * Runs directives with explicit limits in one standalone source unit.
     *
     * @param limits the conditional nesting limit to use
     * @param directives directive text after the introducer, without terminators
     * @return the complete state-machine observation
     */
    @NotNull
    private static RunResult run(@NotNull final PreprocessLimits limits,
            @NotNull final List<String> directives) {
        return run(ConditionalKeywords.c(), limits, directives);
    }

    /**
     * Runs directives using explicit keyword spellings in one standalone source unit.
     *
     * @param keywords the conditional spellings to apply
     * @param limits the conditional nesting limit to use
     * @param directives directive text after the introducer, without terminators
     * @return the complete state-machine observation
     */
    @NotNull
    private static RunResult run(@NotNull final ConditionalKeywords keywords,
            @NotNull final PreprocessLimits limits,
            @NotNull final List<String> directives) {
        final StringBuilder text = new StringBuilder();
        for (final String directive : directives) {
            text.append('#').append(directive).append('\n').append("b\n");
        }
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("test", text.toString()));
        final Diagnostics diagnostics = Diagnostics.create();
        final ConditionalStack stack = new ConditionalStack(keywords, limits, diagnostics);
        final RecordingHost host = new RecordingHost(diagnostics);
        host.attach(stack);
        final ArrayList<Boolean> executed = new ArrayList<>(directives.size());
        final ArrayList<Boolean> activity = new ArrayList<>(directives.size());
        stack.enterUnit(unit);
        int start = 0;
        for (final String directive : directives) {
            final int lineEnd = start + directive.length() + 1;
            final int resume = lineEnd + 1;
            executed.add(apply(stack, host, directiveLine(unit, start, lineEnd), resume));
            activity.add(stack.isActive());
            start = resume + 2;
        }
        stack.exitUnit();
        final DiagnosticList reported = diagnostics.finish();
        return new RunResult(
                List.copyOf(executed),
                List.copyOf(activity),
                stack.inactiveRanges(),
                reported,
                List.copyOf(host.log),
                List.copyOf(host.state),
                stack.depth(),
                stack.frameDepth(),
                stack.innermostOpener());
    }

    /**
     * Creates a stack with conventional C-family keywords.
     *
     * @param limits the finite run limits
     * @param diagnostics the open collector
     * @return a new empty stack
     */
    @NotNull
    private static ConditionalStack stack(@NotNull final PreprocessLimits limits,
            @NotNull final Diagnostics diagnostics) {
        return new ConditionalStack(ConditionalKeywords.c(), limits, diagnostics);
    }

    /**
     * Builds a directive line from a hash-prefixed slice.
     *
     * @param unit the containing unit
     * @param start the hash offset
     * @param end the offset before the terminator
     * @return the validated directive line
     */
    @NotNull
    private static DirectiveLine directiveLine(@NotNull final SourceUnit unit,
            final int start,
            final int end) {
        final String spelling = unit.text().slice(start + 1, end);
        final int blank = spelling.indexOf(' ');
        final int nameLength = blank < 0 ? spelling.length() : blank;
        return DirectiveLine.of(unit, unit.span(start, end), unit.span(start + 1, start + 1 + nameLength));
    }

    /**
     * Classifies and applies one line, failing the test immediately for a non-conditional spelling.
     *
     * @param stack the stack under test
     * @param host the recording host
     * @param line the conditional line
     * @param resume the offset after its terminator
     * @return whether the line occupied an active context
     */
    private static boolean apply(@NotNull final ConditionalStack stack,
            @NotNull final ConditionalHost host,
            @NotNull final DirectiveLine line,
            final int resume) {
        final ConditionalDirective kind = Objects.requireNonNull(
                stack.classify(line.name()), "test directive must classify");
        return stack.apply(kind, line, resume, host);
    }

    /**
     * Extracts stable diagnostic ids in emission order.
     *
     * @param diagnostics the retained diagnostics
     * @return the diagnostic ids in list order
     */
    @NotNull
    private static List<String> codes(@NotNull final DiagnosticList diagnostics) {
        final ArrayList<String> result = new ArrayList<>(diagnostics.size());
        for (int index = 0; index < diagnostics.size(); index++) {
            result.add(Objects.requireNonNull(diagnostics.get(index).code(), "coded diagnostic").id());
        }
        return List.copyOf(result);
    }

    /**
     * Captures the externally observable result of one direct script run.
     *
     * @param executed active-context return values in directive order
     * @param activity activity after each directive
     * @param ranges inactive ranges in closing order
     * @param diagnostics diagnostics in emission order
     * @param hostLog host calls in order
     * @param hostState callback-visible state in order
     * @param depth final conditional depth
     * @param frameDepth final frame depth
     * @param innermostOpener final innermost opener
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record RunResult(@NotNull List<Boolean> executed,
            @NotNull List<Boolean> activity,
            @NotNull List<Span> ranges,
            @NotNull DiagnosticList diagnostics,
            @NotNull List<String> hostLog,
            @NotNull List<String> hostState,
            int depth,
            int frameDepth,
            @Nullable Span innermostOpener) {
    }

    /**
     * Evaluates literal test conditions while recording calls and callback-visible stack state.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static class RecordingHost implements ConditionalHost {

        /**
         * Stores the collector used to report invalid literal conditions.
         */
        @NotNull
        private final Diagnostics diagnostics;

        /**
         * Optionally forces expression forms to one truth value.
         */
        @Nullable
        private final Boolean forced;

        /**
         * Stores host calls in encounter order.
         */
        @NotNull
        private final ArrayList<String> log = new ArrayList<>();

        /**
         * Stores callback-visible state in encounter order.
         */
        @NotNull
        private final ArrayList<String> state = new ArrayList<>();

        /**
         * Stores the observed stack after attachment.
         */
        @Nullable
        private ConditionalStack stack;

        /**
         * Creates a host that interprets {@code T}, {@code F}, and {@code I} literally.
         *
         * @param diagnostics the collector used for invalid conditions
         */
        private RecordingHost(@NotNull final Diagnostics diagnostics) {
            this(diagnostics, null);
        }

        /**
         * Creates a host with an optional forced expression result.
         *
         * @param diagnostics the collector used for invalid conditions
         * @param forced the forced result, or {@code null} for literal interpretation
         */
        private RecordingHost(@NotNull final Diagnostics diagnostics, @Nullable final Boolean forced) {
            this.diagnostics = diagnostics;
            this.forced = forced;
        }

        /**
         * Attaches the stack whose callback state is recorded.
         *
         * @param value the active stack
         */
        private void attach(@NotNull final ConditionalStack value) {
            this.stack = value;
        }

        /**
         * Evaluates a literal expression and records the callback.
         *
         * @param line the expression directive
         * @return its literal or forced result
         */
        @NotNull
        @Override
        public Condition evaluate(@NotNull final DirectiveLine line) {
            this.record("evaluate", line);
            if (this.forced != null) {
                return Condition.of(this.forced);
            }
            return this.literal(line);
        }

        /**
         * Evaluates a literal defined-name test and records the callback.
         *
         * @param line the defined-family directive
         * @return true for {@code D}, false for {@code U}, or invalid otherwise
         */
        @NotNull
        @Override
        public Condition isDefined(@NotNull final DirectiveLine line) {
            this.record("defined", line);
            return switch (line.argumentText()) {
                case "D" -> Condition.of(true);
                case "U" -> Condition.of(false);
                default -> this.invalid(line);
            };
        }

        /**
         * Records a structurally valid trailing argument.
         *
         * @param line the directive carrying extra text
         */
        @Override
        public void extraArgument(@NotNull final DirectiveLine line) {
            this.record("extra", line);
        }

        /**
         * Interprets expression test literals.
         *
         * @param line the expression directive
         * @return its true, false, or invalid value
         */
        @NotNull
        private Condition literal(@NotNull final DirectiveLine line) {
            return switch (line.argumentText()) {
                case "T" -> Condition.of(true);
                case "F" -> Condition.of(false);
                default -> this.invalid(line);
            };
        }

        /**
         * Reports one invalid test literal and returns its proof-bearing value.
         *
         * @param line the invalid directive
         * @return an invalid condition carrying the emitted proof
         */
        @NotNull
        private Condition invalid(@NotNull final DirectiveLine line) {
            final ErrorReported proof = this.diagnostics.error(
                    PreprocessCodes.INVALID_CONDITION,
                    line.argument(),
                    Arg.text("detail", line.argumentText()));
            return new Condition.Invalid(proof);
        }

        /**
         * Records the call and any attached callback-visible stack state.
         *
         * @param operation the short operation name
         * @param line the callback line
         */
        private void record(@NotNull final String operation, @NotNull final DirectiveLine line) {
            this.log.add(operation + '@' + line.line().start());
            if (this.stack != null) {
                this.state.add("active=" + this.stack.isActive()
                        + " depth=" + this.stack.depth()
                        + " opener=" + this.stack.innermostOpener());
            }
        }
    }

    /**
     * Violates the host return contract to verify the stack's null guard.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NullHost extends RecordingHost {

        /**
         * Creates the deliberately invalid host.
         *
         * @param diagnostics the otherwise unused collector
         */
        private NullHost(@NotNull final Diagnostics diagnostics) {
            super(diagnostics);
        }

        /**
         * Returns {@code null} deliberately.
         *
         * @param line the ignored line
         * @return {@code null}
         */
        @Nullable
        @Override
        public Condition evaluate(@NotNull final DirectiveLine line) {
            return null;
        }
    }

    /**
     * Attempts to alter the entered-unit stack from its second expression callback.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FrameReentrantHost extends RecordingHost {

        /**
         * Stores the stack whose frame ownership the callback attempts to alter.
         */
        @NotNull
        private final ConditionalStack stack;

        /**
         * Stores the unit passed to an attempted nested entry.
         */
        @NotNull
        private final SourceUnit included;

        /**
         * Selects an exit attempt instead of an entry attempt.
         */
        private final boolean exits;

        /**
         * Counts expression evaluations to preserve a false opening branch.
         */
        private int evaluations;

        /**
         * Creates a host that attempts its frame operation while evaluating an {@code elif}.
         *
         * @param diagnostics the collector used by inherited behavior
         * @param stack the active conditional stack
         * @param included the unit used by an entry attempt
         * @param exits whether to attempt an exit rather than an entry
         */
        private FrameReentrantHost(@NotNull final Diagnostics diagnostics,
                @NotNull final ConditionalStack stack,
                @NotNull final SourceUnit included,
                final boolean exits) {
            super(diagnostics);
            this.stack = stack;
            this.included = included;
            this.exits = exits;
        }

        /**
         * Returns false for the opener and attempts the prohibited frame change for the {@code elif}.
         *
         * @param line the evaluated condition line
         * @return the literal condition when no prohibited operation was accepted
         * @throws IllegalStateException from the frame-operation guard
         */
        @NotNull
        @Override
        public Condition evaluate(@NotNull final DirectiveLine line) {
            this.evaluations++;
            if (this.evaluations == 1) {
                return Condition.of(false);
            }
            if (this.exits) {
                this.stack.exitUnit();
            } else {
                this.stack.enterUnit(this.included);
            }
            return Condition.of(true);
        }
    }

    /**
     * Attempts one recursive application from its expression callback.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ReentrantHost extends RecordingHost {

        /**
         * Stores the stack being re-entered.
         */
        @NotNull
        private final ConditionalStack stack;

        /**
         * Stores the resume offset reused by the recursive call.
         */
        private final int resume;

        /**
         * Creates a host targeting one active stack.
         *
         * @param diagnostics the collector used by inherited behavior
         * @param stack the stack to re-enter
         * @param resume the recursive call's resume offset
         */
        private ReentrantHost(@NotNull final Diagnostics diagnostics,
                @NotNull final ConditionalStack stack,
                final int resume) {
            super(diagnostics);
            this.stack = stack;
            this.resume = resume;
        }

        /**
         * Re-enters the stack with the same line.
         *
         * @param line the outer callback line
         * @return never returns normally
         * @throws IllegalStateException from the stack's re-entry guard
         */
        @NotNull
        @Override
        public Condition evaluate(@NotNull final DirectiveLine line) {
            this.stack.apply(ConditionalDirective.IF, line, this.resume, this);
            throw new AssertionError("re-entry must fail");
        }
    }
}
