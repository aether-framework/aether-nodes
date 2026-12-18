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

package de.splatgames.aether.nodes.jvm.define;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.NoteKind;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.jvm.EmittedClass;
import de.splatgames.aether.nodes.jvm.JvmCodes;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.lang.invoke.MethodHandle;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic bounded AN0729 conversion and retained exception state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ClassDefinitionExceptionTest {

    @Test
    @DisplayName("the exception retains its cause and one immutable AN0729 diagnostic")
    void retainsStructuredFailure() {
        final ClassDesc name = ClassDesc.of("generated.Bad");
        final VerifyError cause = new VerifyError("Bad type on operand stack");
        final ClassDefinitionException exception = new ClassDefinitionException(name, cause);
        final Diagnostic diagnostic = exception.toDiagnostic();

        assertAll(
                () -> assertThat(exception.className()).isEqualTo(name),
                () -> assertThat(exception.getCause()).isSameAs(cause),
                () -> assertThat(exception.toDiagnostic()).isSameAs(diagnostic),
                () -> assertThat(diagnostic.code()).isSameAs(JvmCodes.DEFINITION_FAILED),
                () -> assertThat(diagnostic.severity()).isSameAs(Severity.BUG),
                () -> assertThat(diagnostic.message().toPlainString())
                        .isEqualTo("class `generated.Bad` could not be defined: Bad type on operand stack"),
                () -> assertThat(exception.getMessage()).isEqualTo(diagnostic.message().toPlainString()),
                () -> assertThat(diagnostic.anchorSpan()).isNull(),
                () -> assertThat(diagnostic.notes()).extracting(note -> note.kind())
                        .containsExactly(NoteKind.NOTE, NoteKind.HELP));
    }

    @Test
    @DisplayName("a cause without a message uses its simple class name")
    void describesMessageLessCause() {
        final ClassDefinitionException exception = new ClassDefinitionException(
                ClassDesc.of("generated.Empty"), new LinkageError());

        assertAll(
                () -> assertThat(exception.getMessage())
                        .isEqualTo("class `generated.Empty` could not be defined: LinkageError"),
                () -> assertThat(exception.toDiagnostic().notes()).hasSize(1),
                () -> assertThat(exception.toDiagnostic().notes().getFirst().message().toPlainString())
                        .isEqualTo("the JVM reported java.lang.LinkageError"));
    }

    @Test
    @DisplayName("only sixteen non-blank detail lines are retained")
    void capsDetailNotes() {
        final StringBuilder message = new StringBuilder("headline");
        for (int index = 1; index <= 20; index++) {
            message.append('\n').append(" detail ").append(index).append(' ');
        }
        final ClassDefinitionException exception = new ClassDefinitionException(
                ClassDesc.of("generated.ManyLines"), new LinkageError(message.toString()));

        assertAll(
                () -> assertThat(exception.toDiagnostic().notes()).hasSize(17),
                () -> assertThat(exception.toDiagnostic().notes().get(1).message().toPlainString())
                        .isEqualTo("detail 1"),
                () -> assertThat(exception.toDiagnostic().notes().getLast().message().toPlainString())
                        .isEqualTo("detail 16"));
    }

    @Test
    @DisplayName("headlines and detail notes are capped without splitting surrogate pairs")
    void capsTextAtFiveHundredTwelveUnits() {
        final String headline = "a".repeat(511) + "😀" + "tail";
        final String detail = "b".repeat(600);
        final ClassDefinitionException exception = new ClassDefinitionException(
                ClassDesc.of("generated.Long"), new LinkageError(headline + "\n" + detail));
        final String renderedHeadline = exception.toDiagnostic().message().toPlainString();
        final String renderedDetail = exception.toDiagnostic().notes().get(1).message().toPlainString();

        assertAll(
                () -> assertThat(renderedHeadline).endsWith("a".repeat(511)),
                () -> assertThat(renderedHeadline).doesNotContain("😀"),
                () -> assertThat(renderedDetail).hasSize(512).isEqualTo("b".repeat(512)));
    }

    @Test
    @DisplayName("hidden class addresses are removed from headlines and detail notes")
    void stripsHiddenAddresses() {
        final ClassDefinitionException exception = new ClassDefinitionException(
                ClassDesc.of("generated.Hidden"),
                new VerifyError("Bad type\nLocation:\n  p/V+0x0000000033041000.run()I @1"));

        assertThat(exception.toDiagnostic().notes())
                .extracting(note -> note.message().toPlainString())
                .noneMatch(message -> message.contains("0x"))
                .contains("p/V.run()I @1");
    }

    @Test
    @DisplayName("a hidden cause type is reported without its run-specific VM address")
    void stripsHiddenCauseTypeAddress() throws Throwable {
        final DefinerAnchor anchor = DefineFixtures.anchor();
        final ClassDesc name = ClassDesc.of(anchor.packageName(), "HiddenCause");
        final EmittedClass emitted = DefineFixtures.hiddenLinkageError(name);
        final DefinedClass defined = ClassDefiner.hidden(anchor).define(emitted, null);
        final Throwable cause = catchFailure(defined.findStatic(
                "fail", MethodTypeDesc.of(ConstantDescs.CD_void)));
        final ClassDefinitionException exception = new ClassDefinitionException(name, cause);

        assertAll(
                () -> assertThat(cause.getClass().isHidden()).isTrue(),
                () -> assertThat(cause.getClass().getName()).contains("/0x"),
                () -> assertThat(exception.toDiagnostic().notes().getFirst().message().toPlainString())
                        .isEqualTo("the JVM reported de.splatgames.aether.nodes.jvm.define.HiddenCause")
                        .doesNotContain("0x"));
    }

    @Test
    @DisplayName("the constructor rejects null class names and causes")
    void rejectsNullState() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(
                                () -> new ClassDefinitionException(null, new LinkageError()))
                        .withMessage("className"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> new ClassDefinitionException(ClassDesc.of("generated.Bad"), null))
                        .withMessage("cause"));
    }

    /**
     * Invokes a generated no-argument handle and returns its failure.
     *
     * @param handle the generated handle
     * @return the throwable raised by generated execution
     * @throws AssertionError if the generated method returns normally
     */
    @NotNull
    private static Throwable catchFailure(@NotNull final MethodHandle handle) {
        try {
            handle.invokeExact();
        } catch (final Throwable failure) {
            return failure;
        }
        throw new AssertionError("generated method returned normally");
    }
}
