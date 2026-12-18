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

package de.splatgames.aether.nodes.wasm.internal;

import de.splatgames.aether.nodes.wasm.type.AbsHeapType;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.ValType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies atomic operand, control-frame and local-initialization checking.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class OperatorCheckerTest {

    @Test
    @DisplayName("keeps the operand stack unchanged after mismatch and underflow")
    void appliesSignaturesAtomically() {
        final OperatorChecker mismatch = checker(List.of(), List.of());
        push(mismatch, NumType.I64, NumType.I32);
        final CheckFailure wrongType = catchThrowableOfType(
                CheckFailure.class,
                () -> mismatch.apply(
                        "i32.add",
                        List.of(NumType.I32, NumType.I32),
                        List.of(NumType.I32)));

        final OperatorChecker underflow = checker(List.of(), List.of());
        push(underflow, NumType.I32);
        final CheckFailure tooFew = catchThrowableOfType(
                CheckFailure.class,
                () -> underflow.apply(
                        "i32.add",
                        List.of(NumType.I32, NumType.I32),
                        List.of(NumType.I32)));

        assertAll(
                () -> assertThat(wrongType.detail()).isEqualTo("operand type mismatch"),
                () -> assertThat(wrongType.instruction()).isEqualTo("i32.add"),
                () -> assertThat(wrongType.expected())
                        .containsExactly(NumType.I32, NumType.I32),
                () -> assertThat(wrongType.actual()).containsExactly(NumType.I64, NumType.I32),
                () -> assertThat(mismatch.stack()).containsExactly(NumType.I64, NumType.I32),
                () -> assertThat(tooFew.detail()).isEqualTo("operand stack underflow"),
                () -> assertThat(tooFew.actual()).containsExactly(NumType.I32),
                () -> assertThat(underflow.stack()).containsExactly(NumType.I32));
    }

    @Test
    @DisplayName("uses bottom only for values absent at an unreachable frame height")
    void checksValuesAfterUnreachablePrecisely() {
        final OperatorChecker polymorphic = checker(List.of(), List.of(NumType.I32));
        polymorphic.unreachable();
        polymorphic.apply(
                "i32.add",
                List.of(NumType.I32, NumType.I32),
                List.of(NumType.I32));
        polymorphic.finish();

        final OperatorChecker typed = checker(List.of(), List.of());
        typed.unreachable();
        push(typed, NumType.I64);
        final CheckFailure failure = catchThrowableOfType(
                CheckFailure.class,
                () -> typed.apply(
                        "i32.add",
                        List.of(NumType.I32, NumType.I32),
                        List.of(NumType.I32)));

        assertAll(
                () -> assertThat(failure.detail()).isEqualTo("operand type mismatch"),
                () -> assertThat(failure.actual()).containsExactly(NumType.I64),
                () -> assertThat(typed.stack()).containsExactly(NumType.I64),
                () -> assertThat(typed.isUnreachable()).isTrue());
    }

    @Test
    @DisplayName("checks every untyped select category and preserves bottom polymorphism")
    void checksUntypedSelect() {
        final OperatorChecker numeric = checker(List.of(), List.of());
        push(numeric, NumType.I32, NumType.I32, NumType.I32);
        numeric.select();

        final OperatorChecker reference = checker(List.of(), List.of());
        push(reference, RefType.FUNCREF, RefType.FUNCREF, NumType.I32);
        final CheckFailure category = catchThrowableOfType(CheckFailure.class, reference::select);

        final OperatorChecker different = checker(List.of(), List.of());
        push(different, NumType.I32, NumType.I64, NumType.I32);
        final CheckFailure mismatch = catchThrowableOfType(CheckFailure.class, different::select);

        final OperatorChecker bottom = checker(List.of(), List.of());
        bottom.unreachable();
        push(bottom, NumType.I32);
        bottom.select();

        final OperatorChecker bottomReference = checker(List.of(), List.of());
        bottomReference.unreachable();
        push(bottomReference, RefType.FUNCREF, NumType.I32);
        final CheckFailure mixed = catchThrowableOfType(CheckFailure.class, bottomReference::select);

        final OperatorChecker typed = checker(List.of(), List.of());
        push(typed, RefType.FUNCREF, RefType.FUNCREF, NumType.I32);
        typed.select(RefType.FUNCREF);

        assertAll(
                () -> assertThat(numeric.stack()).containsExactly(NumType.I32),
                () -> assertThat(category.detail()).isEqualTo(
                        "select without a type requires two numeric or two vector operands"),
                () -> assertThat(mismatch.detail()).isEqualTo("select operands have different types"),
                () -> assertThat(bottom.stack()).containsExactly(ValType.Bottom.INSTANCE),
                () -> assertThat(mixed.detail()).isEqualTo(
                        "select without a type requires two numeric or two vector operands"),
                () -> assertThat(typed.stack()).containsExactly(RefType.FUNCREF));
    }

    @Test
    @DisplayName("requires one-armed conditional parameters to match its results")
    void checksOneArmedConditionalShape() {
        final OperatorChecker missingElse = checker(List.of(), List.of());
        push(missingElse, NumType.I32);
        missingElse.enter(
                "if",
                OperatorChecker.FrameKind.IF,
                List.of(),
                List.of(NumType.I32),
                "the if at offset 0");
        push(missingElse, NumType.I32);
        final CheckFailure failure = catchThrowableOfType(CheckFailure.class, missingElse::exit);

        final OperatorChecker sameShape = checker(List.of(), List.of());
        push(sameShape, NumType.I32, NumType.I32);
        sameShape.enter(
                "if",
                OperatorChecker.FrameKind.IF,
                List.of(NumType.I32),
                List.of(NumType.I32),
                "the if at offset 0");
        final OperatorChecker.FrameKind closed = sameShape.exit();

        assertAll(
                () -> assertThat(failure.detail()).isEqualTo(
                        "the if at offset 0 has no else branch, so its parameters must match its results"),
                () -> assertThat(failure.expected()).containsExactly(NumType.I32),
                () -> assertThat(failure.actual()).isEmpty(),
                () -> assertThat(missingElse.frameCount()).isEqualTo(2),
                () -> assertThat(missingElse.stack()).containsExactly(NumType.I32),
                () -> assertThat(closed).isEqualTo(OperatorChecker.FrameKind.IF));
    }

    @Test
    @DisplayName("names else when the then branch has the wrong result stack")
    void namesElseForAnInvalidThenBranch() {
        final OperatorChecker checker = checker(List.of(), List.of());
        push(checker, NumType.I32);
        checker.enter(
                "if",
                OperatorChecker.FrameKind.IF,
                List.of(),
                List.of(),
                "the if at offset 2");
        push(checker, NumType.I32);

        final CheckFailure failure = catchThrowableOfType(
                CheckFailure.class,
                () -> checker.elseBranch("the else branch of the if at offset 2"));

        assertAll(
                () -> assertThat(failure.detail()).isEqualTo("the if at offset 2 ends with the wrong operand stack"),
                () -> assertThat(failure.instruction()).isEqualTo("else"),
                () -> assertThat(failure.expected()).isEmpty(),
                () -> assertThat(failure.actual()).containsExactly(NumType.I32),
                () -> assertThat(checker.stack()).containsExactly(NumType.I32),
                () -> assertThat(checker.frameKind(0)).isEqualTo(OperatorChecker.FrameKind.IF));
    }

    @Test
    @DisplayName("checks branch-table arity even in unreachable code")
    void checksBranchTableArity() {
        final OperatorChecker reachable = mixedArityFrames();
        final CheckFailure first = catchThrowableOfType(
                CheckFailure.class,
                () -> reachable.branchTable(new int[]{1}, 0));

        final OperatorChecker unreachable = mixedArityFrames();
        unreachable.unreachable();
        final CheckFailure second = catchThrowableOfType(
                CheckFailure.class,
                () -> unreachable.branchTable(new int[]{1}, 0));

        assertAll(
                () -> assertThat(first.detail())
                        .isEqualTo("br_table target 1 carries 0 values, but the default target carries 1"),
                () -> assertThat(first.expected()).containsExactly(NumType.I32),
                () -> assertThat(second.detail()).isEqualTo(first.detail()),
                () -> assertThat(reachable.frameCount()).isEqualTo(2),
                () -> assertThat(unreachable.frameCount()).isEqualTo(2),
                () -> assertThat(unreachable.isUnreachable()).isTrue());
    }

    @Test
    @DisplayName("checks all branch-table targets against the same carried values")
    void checksBranchTableTargetsAgainstSameValues() {
        final OperatorChecker checker = checker(List.of(), List.of(NumType.I32));
        checker.enter(
                "block",
                OperatorChecker.FrameKind.BLOCK,
                List.of(),
                List.of(NumType.I32),
                "outer");
        checker.enter(
                "block",
                OperatorChecker.FrameKind.BLOCK,
                List.of(),
                List.of(NumType.I32),
                "inner");
        push(checker, NumType.I32, NumType.I32);

        checker.branchTable(new int[]{0}, 1);

        assertAll(
                () -> assertThat(checker.stack()).isEmpty(),
                () -> assertThat(checker.isUnreachable()).isTrue());
    }

    @Test
    @DisplayName("leaves every failed stateful operation unchanged")
    void keepsStatefulFailuresAtomic() {
        final OperatorChecker exit = checker(List.of(), List.of());
        exit.enter("block", OperatorChecker.FrameKind.BLOCK, List.of(), List.of(NumType.I32), "block");
        final CheckFailure exitFailure = catchThrowableOfType(CheckFailure.class, exit::exit);

        final OperatorChecker elseBranch = checker(List.of(), List.of());
        elseBranch.enter("block", OperatorChecker.FrameKind.BLOCK, List.of(), List.of(), "block");
        final CheckFailure elseFailure = catchThrowableOfType(
                CheckFailure.class,
                () -> elseBranch.elseBranch("else"));

        final OperatorChecker branchTable = mixedArityFrames();
        final CheckFailure branchTableFailure = catchThrowableOfType(
                CheckFailure.class,
                () -> branchTable.branchTable(new int[]{1}, 0));

        final OperatorChecker branchIf = checker(List.of(), List.of());
        final CheckFailure branchIfFailure = catchThrowableOfType(CheckFailure.class, () -> branchIf.branchIf(0));

        final OperatorChecker select = checker(List.of(), List.of());
        push(select, NumType.I32, NumType.I64, NumType.I32);
        final CheckFailure selectFailure = catchThrowableOfType(CheckFailure.class, select::select);

        final RefType nonNullFunction = new RefType(false, AbsHeapType.FUNC);
        final OperatorChecker localSet = checker(List.of(), List.of());
        final int local = localSet.declareLocal(nonNullFunction);
        push(localSet, NumType.I32);
        final CheckFailure localSetFailure = catchThrowableOfType(
                CheckFailure.class,
                () -> localSet.localSet(local));
        final CheckFailure uninitialized = catchThrowableOfType(
                CheckFailure.class,
                () -> localSet.localGet(local));

        final OperatorChecker refIsNull = checker(List.of(), List.of());
        push(refIsNull, NumType.I32);
        final CheckFailure refIsNullFailure = catchThrowableOfType(CheckFailure.class, refIsNull::refIsNull);

        assertAll(
                () -> assertThat(exitFailure.detail()).isEqualTo("block ends with the wrong operand stack"),
                () -> assertThat(elseFailure.detail())
                        .isEqualTo("else requires an if without else as the innermost structured instruction"),
                () -> assertThat(branchTableFailure.detail()).startsWith("br_table target 1 carries 0 values"),
                () -> assertThat(branchIfFailure.detail()).isEqualTo("operand stack underflow"),
                () -> assertThat(selectFailure.detail()).isEqualTo("select operands have different types"),
                () -> assertThat(localSetFailure.detail()).isEqualTo("operand type mismatch"),
                () -> assertThat(refIsNullFailure.detail()).isEqualTo("ref.is_null requires a reference operand"),
                () -> assertThat(exit.stack()).isEmpty(),
                () -> assertThat(exit.frameCount()).isEqualTo(2),
                () -> assertThat(exit.isUnreachable()).isFalse(),
                () -> assertThat(elseBranch.stack()).isEmpty(),
                () -> assertThat(elseBranch.frameCount()).isEqualTo(2),
                () -> assertThat(elseBranch.isUnreachable()).isFalse(),
                () -> assertThat(branchTable.stack()).isEmpty(),
                () -> assertThat(branchTable.frameCount()).isEqualTo(2),
                () -> assertThat(branchTable.isUnreachable()).isFalse(),
                () -> assertThat(branchIf.stack()).isEmpty(),
                () -> assertThat(branchIf.frameCount()).isOne(),
                () -> assertThat(branchIf.isUnreachable()).isFalse(),
                () -> assertThat(select.stack()).containsExactly(NumType.I32, NumType.I64, NumType.I32),
                () -> assertThat(select.frameCount()).isOne(),
                () -> assertThat(select.isUnreachable()).isFalse(),
                () -> assertThat(localSet.stack()).containsExactly(NumType.I32),
                () -> assertThat(localSet.frameCount()).isOne(),
                () -> assertThat(localSet.isUnreachable()).isFalse(),
                () -> assertThat(uninitialized.detail())
                        .isEqualTo("local.get of the uninitialized non-defaultable local 0"),
                () -> assertThat(refIsNull.stack()).containsExactly(NumType.I32),
                () -> assertThat(refIsNull.frameCount()).isOne(),
                () -> assertThat(refIsNull.isUnreachable()).isFalse());
    }

    @Test
    @DisplayName("keeps the remaining mutating checker failures atomic")
    void keepsRemainingStatefulFailuresAtomic() {
        final OperatorChecker enter = checker(List.of(), List.of());
        final CheckFailure enterFailure = catchThrowableOfType(
                CheckFailure.class,
                () -> enter.enter(
                        "if",
                        OperatorChecker.FrameKind.IF,
                        List.of(),
                        List.of(),
                        "if"));

        final OperatorChecker branch = checker(List.of(), List.of(NumType.I32));
        final CheckFailure branchFailure = catchThrowableOfType(CheckFailure.class, () -> branch.branch(0));

        final OperatorChecker returned = checker(List.of(), List.of(NumType.I32));
        final CheckFailure returnFailure = catchThrowableOfType(CheckFailure.class, returned::returnValue);

        final RefType nonNullFunction = new RefType(false, AbsHeapType.FUNC);
        final OperatorChecker localTee = checker(List.of(), List.of());
        final int local = localTee.declareLocal(nonNullFunction);
        push(localTee, NumType.I32);
        final CheckFailure localTeeFailure = catchThrowableOfType(
                CheckFailure.class,
                () -> localTee.localTee(local));
        final CheckFailure localUninitialized = catchThrowableOfType(
                CheckFailure.class,
                () -> localTee.localGet(local));

        final OperatorChecker typedSelect = checker(List.of(), List.of());
        push(typedSelect, NumType.I32, NumType.I64, NumType.I32);
        final CheckFailure typedSelectFailure = catchThrowableOfType(
                CheckFailure.class,
                () -> typedSelect.select(NumType.I32));

        final OperatorChecker drop = checker(List.of(), List.of());
        final CheckFailure dropFailure = catchThrowableOfType(CheckFailure.class, drop::drop);

        final OperatorChecker elseBranch = checker(List.of(), List.of());
        push(elseBranch, NumType.I32);
        elseBranch.enter("if", OperatorChecker.FrameKind.IF, List.of(), List.of(), "if");
        push(elseBranch, NumType.I32);
        final CheckFailure elseFailure = catchThrowableOfType(
                CheckFailure.class,
                () -> elseBranch.elseBranch("else"));

        final OperatorChecker finish = checker(List.of(), List.of(NumType.I32));
        final CheckFailure finishFailure = catchThrowableOfType(CheckFailure.class, finish::finish);
        push(finish, NumType.I32);
        finish.finish();

        assertAll(
                () -> assertThat(enterFailure.detail()).isEqualTo("operand stack underflow"),
                () -> assertThat(enter.stack()).isEmpty(),
                () -> assertThat(enter.frameCount()).isOne(),
                () -> assertThat(branchFailure.detail()).isEqualTo("operand stack underflow"),
                () -> assertThat(branch.stack()).isEmpty(),
                () -> assertThat(branch.isUnreachable()).isFalse(),
                () -> assertThat(returnFailure.detail()).isEqualTo("operand stack underflow"),
                () -> assertThat(returned.stack()).isEmpty(),
                () -> assertThat(returned.isUnreachable()).isFalse(),
                () -> assertThat(localTeeFailure.detail()).isEqualTo("operand type mismatch"),
                () -> assertThat(localTee.stack()).containsExactly(NumType.I32),
                () -> assertThat(localUninitialized.detail())
                        .isEqualTo("local.get of the uninitialized non-defaultable local 0"),
                () -> assertThat(typedSelectFailure.detail()).isEqualTo("operand type mismatch"),
                () -> assertThat(typedSelect.stack()).containsExactly(NumType.I32, NumType.I64, NumType.I32),
                () -> assertThat(dropFailure.detail()).isEqualTo("operand stack underflow"),
                () -> assertThat(drop.stack()).isEmpty(),
                () -> assertThat(elseFailure.instruction()).isEqualTo("else"),
                () -> assertThat(elseBranch.stack()).containsExactly(NumType.I32),
                () -> assertThat(elseBranch.frameKind(0)).isEqualTo(OperatorChecker.FrameKind.IF),
                () -> assertThat(finishFailure.detail()).isEqualTo("body ends with the wrong operand stack"));
    }

    @Test
    @DisplayName("conditional branches restore the declared label type rather than an actual subtype")
    void restoresBranchIfLabelTypes() {
        final RefType nonNullFunction = new RefType(false, AbsHeapType.FUNC);
        final OperatorChecker checker = checker(List.of(), List.of());
        checker.enter(
                "block",
                OperatorChecker.FrameKind.BLOCK,
                List.of(),
                List.of(RefType.FUNCREF),
                "block");
        push(checker, nonNullFunction, NumType.I32);

        checker.branchIf(0);

        assertThat(checker.stack()).containsExactly(RefType.FUNCREF);
    }

    @Test
    @DisplayName("uses loop parameters rather than results as label types")
    void usesLoopParametersForBranchLabels() {
        final OperatorChecker branchIf = checker(List.of(), List.of());
        push(branchIf, NumType.I32);
        branchIf.enter(
                "loop",
                OperatorChecker.FrameKind.LOOP,
                List.of(NumType.I32),
                List.of(NumType.I64),
                "loop");
        push(branchIf, NumType.I32);
        branchIf.branchIf(0);

        final OperatorChecker branch = checker(List.of(), List.of());
        push(branch, NumType.I32);
        branch.enter(
                "loop",
                OperatorChecker.FrameKind.LOOP,
                List.of(NumType.I32),
                List.of(NumType.I64),
                "loop");
        push(branch, NumType.I64);
        final CheckFailure failure = catchThrowableOfType(CheckFailure.class, () -> branch.branch(0));

        assertAll(
                () -> assertThat(branchIf.labelTypes(0)).containsExactly(NumType.I32),
                () -> assertThat(branchIf.stack()).containsExactly(NumType.I32),
                () -> assertThat(failure.detail()).isEqualTo("operand type mismatch"),
                () -> assertThat(failure.expected()).containsExactly(NumType.I32),
                () -> assertThat(branch.stack()).containsExactly(NumType.I32, NumType.I64));
    }

    @Test
    @DisplayName("restores conditional parameters and local initialization for an else branch")
    void restoresElseBranchState() {
        final RefType nonNullFunction = new RefType(false, AbsHeapType.FUNC);
        final OperatorChecker checker = checker(List.of(), List.of());
        final int local = checker.declareLocal(nonNullFunction);
        push(checker, NumType.I32, NumType.I32);
        checker.enter(
                "if",
                OperatorChecker.FrameKind.IF,
                List.of(NumType.I32),
                List.of(NumType.I64),
                "if");
        checker.drop();
        push(checker, nonNullFunction);
        checker.localSet(local);
        push(checker, NumType.I64);
        checker.elseBranch("else");
        final CheckFailure uninitialized = catchThrowableOfType(CheckFailure.class, () -> checker.localGet(local));
        checker.drop();
        push(checker, NumType.I64);
        checker.exit();

        assertAll(
                () -> assertThat(uninitialized.detail())
                        .isEqualTo("local.get of the uninitialized non-defaultable local 0"),
                () -> assertThat(checker.stack()).containsExactly(NumType.I64));
    }

    @Test
    @DisplayName("tracks non-defaultable local initialization across control scopes")
    void tracksLocalInitialization() {
        final RefType nonNullFunction = new RefType(false, AbsHeapType.FUNC);
        final OperatorChecker nestedOnly = checker(List.of(), List.of());
        final int nestedLocal = nestedOnly.declareLocal(nonNullFunction);
        final CheckFailure initially = catchThrowableOfType(
                CheckFailure.class,
                () -> nestedOnly.localGet(nestedLocal));
        nestedOnly.enter(
                "block",
                OperatorChecker.FrameKind.BLOCK,
                List.of(),
                List.of(),
                "block");
        push(nestedOnly, nonNullFunction);
        nestedOnly.localSet(nestedLocal);
        nestedOnly.localGet(nestedLocal);
        nestedOnly.drop();
        nestedOnly.exit();
        final CheckFailure reset = catchThrowableOfType(
                CheckFailure.class,
                () -> nestedOnly.localGet(nestedLocal));

        final OperatorChecker outer = checker(List.of(), List.of());
        final int outerLocal = outer.declareLocal(nonNullFunction);
        push(outer, nonNullFunction);
        outer.localSet(outerLocal);
        outer.enter(
                "block",
                OperatorChecker.FrameKind.BLOCK,
                List.of(),
                List.of(),
                "block");
        outer.exit();
        outer.localGet(outerLocal);

        assertAll(
                () -> assertThat(initially.detail())
                        .isEqualTo("local.get of the uninitialized non-defaultable local 0"),
                () -> assertThat(reset.detail()).isEqualTo(initially.detail()),
                () -> assertThat(outer.stack()).containsExactly(nonNullFunction));
    }

    @Test
    @DisplayName("checks tail-call results against the calling function without changing failures")
    void returnCallChecksCalleeResults() {
        final RefType nonNullNoFunction = new RefType(false, AbsHeapType.NOFUNC);
        final OperatorChecker subtype = checker(List.of(), List.of(RefType.FUNCREF));
        subtype.returnCall("return_call", List.of(), List.of(nonNullNoFunction));

        final OperatorChecker arity = checker(List.of(), List.of(NumType.I32));
        final CheckFailure arityFailure = catchThrowableOfType(
                CheckFailure.class,
                () -> arity.returnCall("return_call", List.of(), List.of(NumType.I32, NumType.I32)));

        final OperatorChecker type = checker(List.of(), List.of(NumType.I32));
        push(type, NumType.I64);
        final CheckFailure typeFailure = catchThrowableOfType(
                CheckFailure.class,
                () -> type.returnCall("return_call", List.of(NumType.I64), List.of(NumType.I64)));

        final OperatorChecker bottom = checker(List.of(), List.of());

        assertAll(
                () -> assertThat(subtype.isUnreachable()).isTrue(),
                () -> assertThat(arityFailure.detail()).isEqualTo(
                        "return_call needs callee results that match the results of the calling function"),
                () -> assertThat(arityFailure.expected()).containsExactly(NumType.I32),
                () -> assertThat(arityFailure.actual()).containsExactly(NumType.I32, NumType.I32),
                () -> assertThat(arity.stack()).isEmpty(),
                () -> assertThat(typeFailure.detail()).isEqualTo(arityFailure.detail()),
                () -> assertThat(typeFailure.expected()).containsExactly(NumType.I32),
                () -> assertThat(typeFailure.actual()).containsExactly(NumType.I64),
                () -> assertThat(type.stack()).containsExactly(NumType.I64),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> bottom.returnCall(
                                        "return_call", List.of(), List.of(ValType.Bottom.INSTANCE)))
                        .withMessage("callee result 0 is the stack-only bottom type"));
    }

    @Test
    @DisplayName("tail calls consume operands and make the frame unreachable")
    void returnCallMakesFrameUnreachable() {
        final OperatorChecker checker = checker(List.of(), List.of(NumType.I32));
        push(checker, NumType.I64);

        checker.returnCall("return_call", List.of(NumType.I64), List.of(NumType.I32));

        assertAll(
                () -> assertThat(checker.stack()).isEmpty(),
                () -> assertThat(checker.isUnreachable()).isTrue());
    }

    @Test
    @DisplayName("terminating instructions validate operands and make the frame unreachable")
    void terminatePopsAndMakesFrameUnreachable() {
        final OperatorChecker valid = checker(List.of(), List.of());
        push(valid, NumType.I32);
        valid.terminate("throw", List.of(NumType.I32));

        final OperatorChecker underflow = checker(List.of(), List.of());
        final CheckFailure underflowFailure = catchThrowableOfType(
                CheckFailure.class,
                () -> underflow.terminate("throw", List.of(NumType.I32)));

        final OperatorChecker mismatch = checker(List.of(), List.of());
        push(mismatch, NumType.I64);
        final CheckFailure mismatchFailure = catchThrowableOfType(
                CheckFailure.class,
                () -> mismatch.terminate("throw", List.of(NumType.I32)));

        assertAll(
                () -> assertThat(valid.stack()).isEmpty(),
                () -> assertThat(valid.isUnreachable()).isTrue(),
                () -> assertThat(underflowFailure.detail()).isEqualTo("operand stack underflow"),
                () -> assertThat(underflow.isUnreachable()).isFalse(),
                () -> assertThat(mismatchFailure.detail()).isEqualTo("operand type mismatch"),
                () -> assertThat(mismatch.stack()).containsExactly(NumType.I64),
                () -> assertThat(mismatch.isUnreachable()).isFalse());
    }

    @Test
    @DisplayName("ref.as_non_null removes nullability and rejects non-reference operands")
    void refAsNonNullDropsNullability() {
        final OperatorChecker valid = checker(List.of(), List.of());
        push(valid, RefType.FUNCREF);
        valid.refAsNonNull();

        final OperatorChecker wrong = checker(List.of(), List.of());
        push(wrong, NumType.I32);
        final CheckFailure wrongFailure = catchThrowableOfType(CheckFailure.class, wrong::refAsNonNull);

        final OperatorChecker underflow = checker(List.of(), List.of());
        final CheckFailure underflowFailure = catchThrowableOfType(CheckFailure.class, underflow::refAsNonNull);

        assertAll(
                () -> assertThat(valid.stack()).containsExactly(new RefType(false, AbsHeapType.FUNC)),
                () -> assertThat(wrongFailure.detail()).isEqualTo("ref.as_non_null requires a reference operand"),
                () -> assertThat(wrong.stack()).containsExactly(NumType.I32),
                () -> assertThat(underflowFailure.detail()).isEqualTo("operand stack underflow"));
    }

    @Test
    @DisplayName("br_on_null keeps label values and a non-null fall-through reference")
    void branchOnNullKeepsLabelValues() {
        final OperatorChecker checker = checker(List.of(), List.of());
        checker.enter(
                "block",
                OperatorChecker.FrameKind.BLOCK,
                List.of(),
                List.of(NumType.I32),
                "block");
        push(checker, NumType.I32, RefType.FUNCREF);

        checker.branchOnNull(0);

        assertThat(checker.stack()).containsExactly(
                NumType.I32, new RefType(false, AbsHeapType.FUNC));
    }

    @Test
    @DisplayName("br_on_non_null requires a reference as the last label value")
    void branchOnNonNullNeedsReferenceLabel() {
        final OperatorChecker empty = checker(List.of(), List.of());
        final CheckFailure emptyFailure = catchThrowableOfType(CheckFailure.class, () -> empty.branchOnNonNull(0));

        final OperatorChecker numeric = checker(List.of(), List.of(NumType.I32));
        final CheckFailure numericFailure = catchThrowableOfType(
                CheckFailure.class,
                () -> numeric.branchOnNonNull(0));

        final OperatorChecker mismatch = checker(List.of(), List.of(new RefType(false, AbsHeapType.FUNC)));
        push(mismatch, RefType.EXTERNREF);
        final CheckFailure mismatchFailure = catchThrowableOfType(
                CheckFailure.class,
                () -> mismatch.branchOnNonNull(0));

        final OperatorChecker valid = checker(List.of(), List.of(RefType.FUNCREF));
        push(valid, RefType.FUNCREF);
        valid.branchOnNonNull(0);

        assertAll(
                () -> assertThat(emptyFailure.detail()).isEqualTo(
                        "br_on_non_null targets a label that carries no values"),
                () -> assertThat(numericFailure.detail()).isEqualTo(
                        "br_on_non_null targets a label whose last type is not a reference"),
                () -> assertThat(numericFailure.expected()).containsExactly(NumType.I32),
                () -> assertThat(mismatchFailure.detail()).isEqualTo("operand type mismatch"),
                () -> assertThat(mismatch.stack()).containsExactly(RefType.EXTERNREF),
                () -> assertThat(valid.stack()).isEmpty());
    }

    @Test
    @DisplayName("catch payloads are compared with enclosing label types without mutation")
    void checkCatchComparesPayloadWithLabel() {
        final RefType nonNullException = new RefType(false, AbsHeapType.EXN);
        final OperatorChecker empty = checker(List.of(), List.of());
        empty.checkCatch(0, "catch_all", 0, List.of());

        final OperatorChecker tagged = checker(List.of(), List.of(NumType.I32, RefType.EXNREF));
        tagged.checkCatch(1, "catch_ref", 0, List.of(NumType.I32, nonNullException));

        final OperatorChecker mismatch = checker(List.of(), List.of(NumType.I32));
        final CheckFailure mismatchFailure = catchThrowableOfType(
                CheckFailure.class,
                () -> mismatch.checkCatch(0, "catch_all", 0, List.of()));

        final RefType nonNullNoFunction = new RefType(false, AbsHeapType.NOFUNC);
        final OperatorChecker subtype = checker(List.of(), List.of(RefType.FUNCREF));
        subtype.checkCatch(2, "catch", 0, List.of(nonNullNoFunction));

        final OperatorChecker invalid = checker(List.of(), List.of());
        final CheckFailure depthFailure = catchThrowableOfType(
                CheckFailure.class,
                () -> invalid.checkCatch(0, "catch_all", 3, List.of()));

        assertAll(
                () -> assertThat(empty.stack()).isEmpty(),
                () -> assertThat(tagged.stack()).isEmpty(),
                () -> assertThat(mismatchFailure.detail()).isEqualTo(
                        "catch clause 0 (catch_all) does not match its target label"),
                () -> assertThat(mismatchFailure.instruction()).isEqualTo("try_table"),
                () -> assertThat(mismatchFailure.expected()).containsExactly(NumType.I32),
                () -> assertThat(mismatchFailure.actual()).isEmpty(),
                () -> assertThat(mismatch.stack()).isEmpty(),
                () -> assertThat(subtype.stack()).isEmpty(),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> invalid.checkCatch(
                                        0, "catch", 0, List.of(ValType.Bottom.INSTANCE)))
                        .withMessage("catch payload 0 is the stack-only bottom type"),
                () -> assertThat(depthFailure.detail()).isEqualTo(
                        "try_table targets label depth 3, but only 1 labels are open"));
    }

    @Test
    @DisplayName("try_table frames use their end types as label types")
    void tryTableFrameUsesEndTypesAsLabel() {
        final OperatorChecker checker = checker(List.of(), List.of());
        push(checker, NumType.I32);
        checker.enter(
                "try_table",
                OperatorChecker.FrameKind.TRY_TABLE,
                List.of(NumType.I32),
                List.of(NumType.I64),
                "try_table");
        final List<ValType> labelTypes = checker.labelTypes(0);
        checker.drop();
        push(checker, NumType.I64);
        final OperatorChecker.FrameKind closed = checker.exit();

        final OperatorChecker invalidElse = checker(List.of(), List.of());
        invalidElse.enter(
                "try_table",
                OperatorChecker.FrameKind.TRY_TABLE,
                List.of(),
                List.of(),
                "try_table");
        final CheckFailure elseFailure = catchThrowableOfType(
                CheckFailure.class,
                () -> invalidElse.elseBranch("else"));

        assertAll(
                () -> assertThat(labelTypes).containsExactly(NumType.I64),
                () -> assertThat(closed).isEqualTo(OperatorChecker.FrameKind.TRY_TABLE),
                () -> assertThat(checker.stack()).containsExactly(NumType.I64),
                () -> assertThat(elseFailure.detail()).isEqualTo(
                        "else requires an if without else as the innermost structured instruction"));
    }

    @Test
    @DisplayName("keeps reference bottom values out of numeric and vector operands")
    void keepsReferenceBottomOutOfNumericOperands() {
        final OperatorChecker arithmetic = checker(List.of(), List.of());
        arithmetic.unreachable();
        arithmetic.refAsNonNull();
        final CheckFailure arithmeticFailure = catchThrowableOfType(
                CheckFailure.class,
                () -> arithmetic.apply(
                        "i32.add", List.of(NumType.I32, NumType.I32), List.of(NumType.I32)));

        final OperatorChecker dropped = checker(List.of(), List.of());
        dropped.unreachable();
        dropped.refAsNonNull();
        dropped.drop();

        final OperatorChecker nullable = checker(List.of(), List.of());
        nullable.unreachable();
        nullable.refAsNonNull();
        nullable.refIsNull();

        final OperatorChecker untyped = twoReferenceBottoms();
        push(untyped, NumType.I32);
        final CheckFailure selectFailure = catchThrowableOfType(CheckFailure.class, untyped::select);

        final OperatorChecker branch = checker(List.of(), List.of());
        branch.unreachable();
        branch.branchOnNull(0);
        final CheckFailure branchFailure = catchThrowableOfType(
                CheckFailure.class,
                () -> branch.apply("i32.eqz", List.of(NumType.I32), List.of(NumType.I32)));

        final OperatorChecker typed = twoReferenceBottoms();
        push(typed, NumType.I32);
        typed.select(RefType.FUNCREF);

        final OperatorChecker localReference = checker(List.of(), List.of());
        final int referenceLocal = localReference.declareLocal(RefType.FUNCREF);
        localReference.unreachable();
        localReference.refAsNonNull();
        localReference.localSet(referenceLocal);

        final OperatorChecker localNumeric = checker(List.of(), List.of());
        final int numericLocal = localNumeric.declareLocal(NumType.I32);
        localNumeric.unreachable();
        localNumeric.refAsNonNull();
        final CheckFailure localFailure = catchThrowableOfType(
                CheckFailure.class,
                () -> localNumeric.localSet(numericLocal));

        assertAll(
                () -> assertThat(arithmeticFailure.detail()).isEqualTo("operand type mismatch"),
                () -> assertThat(arithmetic.stack()).containsExactly(ValType.Bottom.INSTANCE),
                () -> assertThat(dropped.stack()).isEmpty(),
                () -> assertThat(nullable.stack()).containsExactly(NumType.I32),
                () -> assertThat(selectFailure.detail()).isEqualTo(
                        "select without a type requires two numeric or two vector operands"),
                () -> assertThat(branchFailure.detail()).isEqualTo("operand type mismatch"),
                () -> assertThat(branch.stack()).containsExactly(ValType.Bottom.INSTANCE),
                () -> assertThat(typed.stack()).containsExactly(RefType.FUNCREF),
                () -> assertThat(localFailure.detail()).isEqualTo("operand type mismatch"));
    }

    @Test
    @DisplayName("clears reference-bottom marks when operands are consumed or truncated")
    void clearsReferenceBottomMarksOnRemoval() {
        final OperatorChecker consumed = checker(List.of(), List.of());
        consumed.unreachable();
        consumed.refAsNonNull();
        consumed.drop();
        push(consumed, NumType.I32, NumType.I32, NumType.I32);
        consumed.select();

        final OperatorChecker truncated = checker(List.of(), List.of());
        truncated.unreachable();
        truncated.refAsNonNull();
        truncated.branch(0);
        push(truncated, NumType.I32, NumType.I32, NumType.I32);
        truncated.select();

        assertAll(
                () -> assertThat(consumed.stack()).containsExactly(NumType.I32),
                () -> assertThat(truncated.stack()).containsExactly(NumType.I32));
    }

    @Test
    @DisplayName("checks repeated operands with bounded expected-stack storage")
    void appliesRepeatedOperands() {
        final OperatorChecker underflow = checker(List.of(), List.of());
        final CheckFailure underflowFailure = catchThrowableOfType(
                CheckFailure.class,
                () -> underflow.applyRepeated(
                        "array.new_fixed", NumType.I32, 1_000_000, RefType.ARRAYREF));

        final OperatorChecker unreachable = checker(List.of(), List.of());
        unreachable.unreachable();
        unreachable.applyRepeated(
                "array.new_fixed", NumType.I32, Integer.MAX_VALUE, RefType.ARRAYREF);

        final OperatorChecker mismatch = checker(List.of(), List.of());
        push(mismatch, NumType.I64, NumType.I32, NumType.I32, NumType.I32);
        final CheckFailure mismatchFailure = catchThrowableOfType(
                CheckFailure.class,
                () -> mismatch.applyRepeated("array.new_fixed", NumType.I32, 4, RefType.ARRAYREF));

        assertAll(
                () -> assertThat(underflowFailure.detail()).isEqualTo("operand stack underflow"),
                () -> assertThat(underflowFailure.expected()).hasSize(16).containsOnly(NumType.I32),
                () -> assertThat(underflow.stack()).isEmpty(),
                () -> assertThat(unreachable.stack()).containsExactly(RefType.ARRAYREF),
                () -> assertThat(mismatchFailure.detail()).isEqualTo("operand type mismatch"),
                () -> assertThat(mismatchFailure.expected()).containsExactly(
                        NumType.I32, NumType.I32, NumType.I32, NumType.I32),
                () -> assertThat(mismatch.stack()).containsExactly(
                        NumType.I64, NumType.I32, NumType.I32, NumType.I32));
    }

    @Test
    @DisplayName("converts references across hierarchies while preserving concrete nullability")
    void convertsReferences() {
        final OperatorChecker polymorphic = checker(List.of(), List.of());
        polymorphic.unreachable();
        polymorphic.convertReference("extern.convert_any", AbsHeapType.ANY, AbsHeapType.EXTERN);

        final OperatorChecker referenceBottom = checker(List.of(), List.of());
        referenceBottom.unreachable();
        referenceBottom.refAsNonNull();
        referenceBottom.convertReference("extern.convert_any", AbsHeapType.ANY, AbsHeapType.EXTERN);

        final OperatorChecker nullable = checker(List.of(), List.of());
        push(nullable, RefType.EXTERNREF);
        nullable.convertReference("any.convert_extern", AbsHeapType.EXTERN, AbsHeapType.ANY);

        final RefType nonNullExtern = new RefType(false, AbsHeapType.EXTERN);
        final OperatorChecker nonNull = checker(List.of(), List.of());
        push(nonNull, nonNullExtern);
        nonNull.convertReference("any.convert_extern", AbsHeapType.EXTERN, AbsHeapType.ANY);

        final OperatorChecker wrongHierarchy = checker(List.of(), List.of());
        push(wrongHierarchy, RefType.FUNCREF);
        final CheckFailure hierarchyFailure = catchThrowableOfType(
                CheckFailure.class,
                () -> wrongHierarchy.convertReference(
                        "any.convert_extern", AbsHeapType.EXTERN, AbsHeapType.ANY));

        final OperatorChecker numeric = checker(List.of(), List.of());
        push(numeric, NumType.I32);
        final CheckFailure numericFailure = catchThrowableOfType(
                CheckFailure.class,
                () -> numeric.convertReference(
                        "any.convert_extern", AbsHeapType.EXTERN, AbsHeapType.ANY));

        assertAll(
                () -> assertThat(polymorphic.stack()).containsExactly(
                        new RefType(false, AbsHeapType.EXTERN)),
                () -> assertThat(referenceBottom.stack()).containsExactly(
                        new RefType(false, AbsHeapType.EXTERN)),
                () -> assertThat(nullable.stack()).containsExactly(RefType.ANYREF),
                () -> assertThat(nonNull.stack()).containsExactly(new RefType(false, AbsHeapType.ANY)),
                () -> assertThat(hierarchyFailure.detail()).isEqualTo("operand type mismatch"),
                () -> assertThat(wrongHierarchy.stack()).containsExactly(RefType.FUNCREF),
                () -> assertThat(numericFailure.detail()).isEqualTo("operand type mismatch"),
                () -> assertThat(numeric.stack()).containsExactly(NumType.I32));
    }

    @Test
    @DisplayName("fails cast branches in structural-check order without changing operands")
    void rejectsInvalidCastBranchesAtomically() {
        final OperatorChecker invalidDepth = checker(List.of(), List.of());
        final CheckFailure depthFailure = catchThrowableOfType(
                CheckFailure.class,
                () -> invalidDepth.branchOnCast(
                        "br_on_cast", 1, RefType.STRUCTREF, RefType.ANYREF, false));

        final OperatorChecker invalidRelation = checker(List.of(), List.of());
        final CheckFailure relationFailure = catchThrowableOfType(
                CheckFailure.class,
                () -> invalidRelation.branchOnCast(
                        "br_on_cast", 0, RefType.STRUCTREF, RefType.ANYREF, false));

        final OperatorChecker emptyLabel = checker(List.of(), List.of());
        final CheckFailure emptyFailure = catchThrowableOfType(
                CheckFailure.class,
                () -> emptyLabel.branchOnCast(
                        "br_on_cast", 0, RefType.ANYREF, RefType.STRUCTREF, false));

        final OperatorChecker numericLabel = checker(List.of(), List.of(NumType.I32));
        final CheckFailure numericFailure = catchThrowableOfType(
                CheckFailure.class,
                () -> numericLabel.branchOnCast(
                        "br_on_cast", 0, RefType.ANYREF, RefType.STRUCTREF, false));

        final RefType nonNullStruct = new RefType(false, AbsHeapType.STRUCT);
        final OperatorChecker narrowLabel = checker(List.of(), List.of(nonNullStruct));
        final CheckFailure carriedFailure = catchThrowableOfType(
                CheckFailure.class,
                () -> narrowLabel.branchOnCast(
                        "br_on_cast", 0, RefType.ANYREF, RefType.STRUCTREF, false));

        final OperatorChecker operands = checker(List.of(), List.of(NumType.I32, RefType.STRUCTREF));
        push(operands, NumType.I64, RefType.ANYREF);
        final CheckFailure operandFailure = catchThrowableOfType(
                CheckFailure.class,
                () -> operands.branchOnCast(
                        "br_on_cast", 0, RefType.ANYREF, RefType.STRUCTREF, false));

        assertAll(
                () -> assertThat(depthFailure.detail())
                        .isEqualTo("br_on_cast targets label depth 1, but only 1 labels are open"),
                () -> assertThat(relationFailure.detail())
                        .isEqualTo("br_on_cast needs a target type that matches its source type"),
                () -> assertThat(emptyFailure.detail())
                        .isEqualTo("br_on_cast targets a label that carries no values"),
                () -> assertThat(numericFailure.detail())
                        .isEqualTo("br_on_cast targets a label whose last type is not a reference"),
                () -> assertThat(carriedFailure.detail())
                        .isEqualTo("br_on_cast sends structref to a label that expects (ref struct)"),
                () -> assertThat(operandFailure.detail()).isEqualTo("operand type mismatch"),
                () -> assertThat(operands.stack()).containsExactly(NumType.I64, RefType.ANYREF));
    }

    @Test
    @DisplayName("restores cast-branch prefixes and the precise fall-through reference")
    void restoresCastBranchFallThroughTypes() {
        final RefType nonNullAny = new RefType(false, AbsHeapType.ANY);
        final RefType nonNullStruct = new RefType(false, AbsHeapType.STRUCT);

        final OperatorChecker successNonNull = checker(
                List.of(), List.of(NumType.I32, nonNullStruct));
        push(successNonNull, NumType.I32, RefType.ANYREF);
        successNonNull.branchOnCast(
                "br_on_cast", 0, RefType.ANYREF, nonNullStruct, false);

        final OperatorChecker successNullable = checker(
                List.of(), List.of(NumType.I32, RefType.STRUCTREF));
        push(successNullable, NumType.I32, RefType.ANYREF);
        successNullable.branchOnCast(
                "br_on_cast", 0, RefType.ANYREF, RefType.STRUCTREF, false);

        final OperatorChecker failureNonNull = checker(
                List.of(), List.of(NumType.I32, RefType.ANYREF));
        push(failureNonNull, NumType.I32, RefType.ANYREF);
        failureNonNull.branchOnCast(
                "br_on_cast_fail", 0, RefType.ANYREF, nonNullStruct, true);

        final OperatorChecker failureNullable = checker(
                List.of(), List.of(NumType.I32, nonNullAny));
        push(failureNullable, NumType.I32, RefType.ANYREF);
        failureNullable.branchOnCast(
                "br_on_cast_fail", 0, RefType.ANYREF, RefType.STRUCTREF, true);

        final OperatorChecker narrowerOperand = checker(List.of(), List.of(nonNullStruct));
        push(narrowerOperand, nonNullStruct);
        narrowerOperand.branchOnCast(
                "br_on_cast", 0, RefType.ANYREF, nonNullStruct, false);

        assertAll(
                () -> assertThat(successNonNull.stack()).containsExactly(NumType.I32, RefType.ANYREF),
                () -> assertThat(successNullable.stack()).containsExactly(NumType.I32, nonNullAny),
                () -> assertThat(failureNonNull.stack()).containsExactly(NumType.I32, nonNullStruct),
                () -> assertThat(failureNullable.stack()).containsExactly(NumType.I32, RefType.STRUCTREF),
                () -> assertThat(narrowerOperand.stack()).containsExactly(RefType.ANYREF));
    }

    @Test
    @DisplayName("stores consecutive local declarations as addressable runs")
    void storesLocalDeclarationRuns() {
        final OperatorChecker checker = checker(List.of(NumType.I32, NumType.I32), List.of());
        checker.declareLocals(NumType.I32, 3);
        checker.declareLocals(NumType.I64, 2);
        checker.declareLocals(NumType.F32, 0);
        final int last = checker.declareLocal(NumType.I64);

        assertAll(
                () -> assertThat(checker.localCount()).isEqualTo(8),
                () -> assertThat(checker.localType(0)).isSameAs(NumType.I32),
                () -> assertThat(checker.localType(1)).isSameAs(NumType.I32),
                () -> assertThat(checker.localType(2)).isSameAs(NumType.I32),
                () -> assertThat(checker.localType(4)).isSameAs(NumType.I32),
                () -> assertThat(checker.localType(5)).isSameAs(NumType.I64),
                () -> assertThat(checker.localType(7)).isSameAs(NumType.I64),
                () -> assertThat(last).isEqualTo(7));
    }

    @Test
    @DisplayName("accepts unsigned local runs and long local indices without expansion")
    void acceptsUnsignedLocalRuns() {
        final OperatorChecker checker = checker(List.of(), List.of());
        checker.declareLocals(NumType.I32, 0xFFFF_FFFFL);

        assertAll(
                () -> assertThat(checker.localCount()).isEqualTo(0xFFFF_FFFFL),
                () -> assertThat(checker.localType(0xFFFF_FFFEL)).isSameAs(NumType.I32),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> checker.localType(0xFFFF_FFFFL))
                        .withMessage("local index 4294967295 is outside 0..4294967294"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> checker.declareLocal(NumType.I32))
                        .withMessage("the next local index exceeds 2147483647: 4294967295"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> checker.declareLocals(NumType.I32, -1)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> checker.declareLocals(ValType.Bottom.INSTANCE, 1))
                        .withMessage("bot is not a declarable local type"));
    }

    @Test
    @DisplayName("tracks non-defaultable locals in long runs and keeps parameters initialized")
    void tracksLongRunInitialization() {
        final RefType nonNullFunction = new RefType(false, AbsHeapType.FUNC);
        final OperatorChecker checker = checker(List.of(nonNullFunction), List.of());
        checker.declareLocals(nonNullFunction, 0xFFFF_FFFFL);
        checker.localGet(0);
        checker.drop();
        final long local = 0xFFFF_FFFFL;
        final CheckFailure before = catchThrowableOfType(CheckFailure.class, () -> checker.localGet(local));
        checker.enter("block", OperatorChecker.FrameKind.BLOCK, List.of(), List.of(), "block");
        push(checker, nonNullFunction);
        checker.localSet(local);
        checker.localGet(local);
        checker.drop();
        checker.exit();
        final CheckFailure after = catchThrowableOfType(CheckFailure.class, () -> checker.localGet(local));

        assertAll(
                () -> assertThat(before.detail())
                        .isEqualTo("local.get of the uninitialized non-defaultable local 4294967295"),
                () -> assertThat(after.detail()).isEqualTo(before.detail()));
    }

    @Test
    @DisplayName("reports the absolute explicit operand height across frames and unreachable code")
    void reportsOperandHeight() {
        final OperatorChecker checker = checker(List.of(), List.of());
        push(checker, NumType.I32);
        checker.enter(
                "block", OperatorChecker.FrameKind.BLOCK, List.of(NumType.I32), List.of(), "block");
        push(checker, NumType.I64, NumType.F32);
        final int nestedHeight = checker.height();
        checker.unreachable();

        assertAll(
                () -> assertThat(nestedHeight).isEqualTo(3),
                () -> assertThat(checker.height()).isZero(),
                () -> assertThat(checker.stack()).isEmpty());
    }

    @Test
    @DisplayName("rejects invalid indices and enforces the finished lifecycle")
    void enforcesContractsAndLifecycle() {
        final OperatorChecker open = checker(List.of(), List.of());
        assertThatIllegalStateException()
                .isThrownBy(open::exit)
                .withMessage("exit() cannot close the function frame; use finish()");
        assertThatIllegalArgumentException().isThrownBy(() -> open.localType(-1));
        assertThatIllegalArgumentException().isThrownBy(() -> open.frameKind(-1));
        assertThatIllegalArgumentException().isThrownBy(() -> open.branch(-1));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> open.declareLocal(ValType.Bottom.INSTANCE))
                .withMessage("bot is not a declarable local type");

        open.enter(
                "block",
                OperatorChecker.FrameKind.BLOCK,
                List.of(),
                List.of(),
                "block");
        assertThatIllegalStateException()
                .isThrownBy(open::finish)
                .withMessage("finish() with 2 structured instructions still open");

        final OperatorChecker finished = checker(List.of(), List.of());
        finished.finish();
        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(finished::stack)
                        .withMessage("the operator checker is finished"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> finished.apply(null, null, null))
                        .withMessage("the operator checker is finished"));
    }

    @Test
    @DisplayName("rejects null constructor inputs before creating a function frame")
    void rejectsNullConstructorInputs() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(
                        () -> new OperatorChecker(null, CheckFailure::new, List.of(), List.of(), "body")),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> new OperatorChecker(OperatorCheckerTest::matches, null, List.of(), List.of(), "body")),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> new OperatorChecker(
                                OperatorCheckerTest::matches, CheckFailure::new, null, List.of(), "body")),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> new OperatorChecker(
                                OperatorCheckerTest::matches, CheckFailure::new, List.of(), null, "body")),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> new OperatorChecker(
                                OperatorCheckerTest::matches, CheckFailure::new, List.of(), List.of(), null)));
    }

    /**
     * Creates an unreachable checker with two explicit reference-bottom operands.
     *
     * @return a checker whose stack reports two bottom values
     */
    @NotNull
    private static OperatorChecker twoReferenceBottoms() {
        final OperatorChecker checker = checker(List.of(), List.of());
        checker.unreachable();
        checker.refAsNonNull();
        checker.apply("bottom", List.of(), List.of(ValType.Bottom.INSTANCE));
        checker.refAsNonNull();
        return checker;
    }

    /**
     * Creates a checker with the test subtype relation and recording failures.
     *
     * @param params function parameters
     * @param results function results
     * @return a new open checker
     */
    @NotNull
    private static OperatorChecker checker(@NotNull final List<ValType> params,
            @NotNull final List<ValType> results) {
        return new OperatorChecker(
                OperatorCheckerTest::matches,
                CheckFailure::new,
                params,
                results,
                "body");
    }

    /**
     * Creates a block whose label carries one value inside a valueless function label.
     *
     * @return the checker with two mixed-arity labels
     */
    @NotNull
    private static OperatorChecker mixedArityFrames() {
        final OperatorChecker checker = checker(List.of(), List.of());
        checker.enter(
                "block",
                OperatorChecker.FrameKind.BLOCK,
                List.of(),
                List.of(NumType.I32),
                "block");
        return checker;
    }

    /**
     * Pushes literal result types through the ordinary signature path.
     *
     * @param checker destination checker
     * @param types values to push in order
     */
    private static void push(@NotNull final OperatorChecker checker,
            @NotNull final ValType @NotNull ... types) {
        checker.apply("const", List.of(), List.of(types));
    }

    /**
     * Implements the reference cases needed by control and local tests.
     *
     * @param sub actual type
     * @param sup expected type
     * @return whether the test hierarchy accepts the assignment
     */
    private static boolean matches(@NotNull final ValType sub, @NotNull final ValType sup) {
        if (sub.equals(sup)) {
            return true;
        }
        if (sub instanceof final RefType actual && sup instanceof final RefType expected) {
            if (actual.nullable() && !expected.nullable()) {
                return false;
            }
            if (actual.heapType() instanceof final AbsHeapType actualHeap
                    && expected.heapType() instanceof final AbsHeapType expectedHeap) {
                return HeapLattice.matchesAbstract(actualHeap, expectedHeap);
            }
        }
        return false;
    }

    /**
     * Records all structured failure-factory arguments for literal assertions.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CheckFailure extends RuntimeException {

        /**
         * Serialization compatibility identifier.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Stable failure detail.
         */
        @NotNull
        private final String detail;

        /**
         * Canonical instruction name.
         */
        @NotNull
        private final String instruction;

        /**
         * Expected stack sequence.
         */
        @NotNull
        private final List<ValType> expected;

        /**
         * Actual innermost-frame stack.
         */
        @NotNull
        private final List<ValType> actual;

        /**
         * Captures one checker failure.
         *
         * @param detail stable failure detail
         * @param instruction canonical instruction name
         * @param expected expected stack sequence
         * @param actual actual stack sequence
         */
        private CheckFailure(@NotNull final String detail,
                @NotNull final String instruction,
                @NotNull final List<ValType> expected,
                @NotNull final List<ValType> actual) {
            super(detail);
            this.detail = detail;
            this.instruction = instruction;
            this.expected = List.copyOf(expected);
            this.actual = List.copyOf(actual);
        }

        /**
         * Returns the stable failure detail.
         *
         * @return failure detail
         */
        @NotNull
        private String detail() {
            return this.detail;
        }

        /**
         * Returns the canonical instruction name.
         *
         * @return instruction name
         */
        @NotNull
        private String instruction() {
            return this.instruction;
        }

        /**
         * Returns the expected stack sequence.
         *
         * @return immutable expected stack
         */
        @NotNull
        private List<ValType> expected() {
            return this.expected;
        }

        /**
         * Returns the actual stack sequence.
         *
         * @return immutable actual stack
         */
        @NotNull
        private List<ValType> actual() {
            return this.actual;
        }
    }
}
