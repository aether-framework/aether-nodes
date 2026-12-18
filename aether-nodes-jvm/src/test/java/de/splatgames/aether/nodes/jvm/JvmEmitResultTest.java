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

package de.splatgames.aether.nodes.jvm;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.jvm.line.JvmLineMap;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.constant.ClassDesc;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the closed immutable result hierarchy and fail-fast boundary.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JvmEmitResultTest {

    @Test
    @DisplayName("Emitted exposes the class warnings and successful branch")
    void exposesEmittedClass() {
        final EmittedClass emittedClass = new EmittedClass(
                ClassDesc.of("p.C"), new byte[]{1}, JvmLineMap.empty(), List.of(), List.of());
        final JvmEmitResult.Emitted result = new JvmEmitResult.Emitted(emittedClass);

        assertAll(
                () -> assertThat(result.emitted()).isSameAs(emittedClass),
                () -> assertThat(result.emittedOrThrow()).isSameAs(emittedClass),
                () -> assertThat(result.diagnostics()).isSameAs(emittedClass.warnings()),
                () -> assertThat(result.isEmitted()).isTrue(),
                () -> assertThat(new JvmEmitResult.Emitted(emittedClass)).isEqualTo(result),
                () -> assertThatNullPointerException().isThrownBy(() -> new JvmEmitResult.Emitted(null))
                        .withMessage("emitted"));
    }

    @Test
    @DisplayName("Failed copies arrays and verifier messages on input and output")
    void copiesFailureState() {
        final Diagnostic diagnostic = failureDiagnostic();
        final byte[] bytes = {1, 2, 3};
        final List<String> verifyErrors = new ArrayList<>(List.of("first", "second"));
        final JvmEmitResult.Failed result = new JvmEmitResult.Failed(
                JvmEmitFailure.CODE_TOO_LARGE, diagnostic, bytes, verifyErrors);
        bytes[0] = 99;
        verifyErrors.clear();
        final byte[] firstRead = result.partialBytes();
        firstRead[1] = 99;

        assertAll(
                () -> assertThat(result.failure()).isSameAs(JvmEmitFailure.CODE_TOO_LARGE),
                () -> assertThat(result.diagnostic()).isSameAs(diagnostic),
                () -> assertThat(result.partialBytes()).containsExactly(1, 2, 3),
                () -> assertThat(result.partialBytes()).isNotSameAs(firstRead),
                () -> assertThat(result.verifyErrors()).containsExactly("first", "second"),
                () -> assertThatThrownBy(() -> result.verifyErrors().add("third"))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThat(result.diagnostics()).containsExactly(diagnostic),
                () -> assertThat(result.isEmitted()).isFalse(),
                () -> assertThat(result).hasToString(
                        "Failed[failure=CODE_TOO_LARGE, code=AN0720, partialBytes=3 bytes, verifyErrors=2]"));
    }

    @Test
    @DisplayName("Failed permits null partial bytes and rejects every other null")
    void validatesFailureState() {
        final Diagnostic diagnostic = failureDiagnostic();
        final List<String> nullElement = new ArrayList<>();
        nullElement.add(null);
        final JvmEmitResult.Failed noBytes = new JvmEmitResult.Failed(
                JvmEmitFailure.CODE_TOO_LARGE, diagnostic, null, List.of());

        assertAll(
                () -> assertThat(noBytes.partialBytes()).isNull(),
                () -> assertThat(noBytes).hasToString(
                        "Failed[failure=CODE_TOO_LARGE, code=AN0720, partialBytes=null, verifyErrors=0]"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> new JvmEmitResult.Failed(null, diagnostic, null, List.of()))
                        .withMessage("failure"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> new JvmEmitResult.Failed(
                                        JvmEmitFailure.CODE_TOO_LARGE, null, null, List.of()))
                        .withMessage("diagnostic"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> new JvmEmitResult.Failed(
                                        JvmEmitFailure.CODE_TOO_LARGE, diagnostic, null, null))
                        .withMessage("verifyErrors"),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> new JvmEmitResult.Failed(
                                JvmEmitFailure.CODE_TOO_LARGE, diagnostic, null, nullElement)));
    }

    @Test
    @DisplayName("Failed equality and hash use array content and deterministic enum ordinals")
    void comparesAndHashesFailureContent() {
        final Diagnostic diagnostic = failureDiagnostic();
        final JvmEmitResult.Failed first = new JvmEmitResult.Failed(
                JvmEmitFailure.CODE_TOO_LARGE, diagnostic, new byte[]{1, 2}, List.of("bad"));
        final JvmEmitResult.Failed equal = new JvmEmitResult.Failed(
                JvmEmitFailure.CODE_TOO_LARGE, diagnostic, new byte[]{1, 2}, List.of("bad"));
        final JvmEmitResult.Failed differentBytes = new JvmEmitResult.Failed(
                JvmEmitFailure.CODE_TOO_LARGE, diagnostic, new byte[]{1, 3}, List.of("bad"));

        assertAll(
                () -> assertThat(first).isEqualTo(equal).hasSameHashCodeAs(equal),
                () -> assertThat(first).isNotEqualTo(differentBytes),
                () -> assertThat(first).isNotEqualTo(null),
                () -> assertThat(first).isNotEqualTo("failure"),
                () -> assertThat(first.hashCode()).isEqualTo(-1_669_977_860));
    }

    @Test
    @DisplayName("Failed emittedOrThrow retains the same failure by identity")
    void throwsForFailedResult() {
        final JvmEmitResult.Failed result = new JvmEmitResult.Failed(
                JvmEmitFailure.CODE_TOO_LARGE, failureDiagnostic(), null, List.of());

        assertThatThrownBy(result::emittedOrThrow)
                .isInstanceOfSatisfying(JvmEmitException.class,
                        exception -> assertThat(exception.failure()).isSameAs(result));
    }

    @Test
    @DisplayName("the sealed result permits exactly Emitted and Failed")
    void hasFrozenPermittedSet() {
        assertThat(Arrays.asList(JvmEmitResult.class.getPermittedSubclasses()))
                .containsExactly(JvmEmitResult.Emitted.class, JvmEmitResult.Failed.class);
    }

    /**
     * Creates one representative code-size failure diagnostic.
     *
     * @return an immutable locationless diagnostic
     */
    @NotNull
    private static Diagnostic failureDiagnostic() {
        return Diagnostic.builder(
                        JvmCodes.CODE_TOO_LARGE,
                        JvmCodes.CODE_TOO_LARGE.template().bind(
                                Arg.code("method", "big()void"), Arg.code("class", "p.Big"),
                                Arg.number("size", 70_001)))
                .help("split the guest function into smaller methods or move constant tables into class data")
                .build();
    }
}
