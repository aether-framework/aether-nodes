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

package de.splatgames.aether.nodes.kit.jvmsig.print;

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.kit.jvmsig.InvalidSignatureException;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureResult;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies raw JVM method-signature rendering and malformed-input diagnostics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SignaturePrinterSignatureTest {

    /**
     * Shared default rendering options.
     */
    private static final SignaturePrintOptions DEFAULTS = SignaturePrintOptions.defaults();

    @Test
    @DisplayName("raw signatures render wildcards, generic outers, and throws clauses")
    void rendersRawSignatures() {
        assertAll(
                () -> assertSignature(
                        "(Ljava/util/List<*>;Ljava/util/List<+Ljava/lang/Number;>;Ljava/util/List<-TT;>;)V",
                        null,
                        "void (java.util.List<?>, java.util.List<? extends Number>, java.util.List<? super T>)"),
                () -> assertSignature("(Lp/Outer<TA;>.In;)V", null, "void (p.Outer<A>.In)"),
                () -> assertSignature("(Lp/Outer.In;)V", null, "void (p.Outer.In)"),
                () -> assertThat(SignaturePrinter.methodSignature(
                        "(Lp/Outer.In;)V", null,
                        DEFAULTS.withNestedSeparator(SignaturePrintOptions.NestedSeparator.DOLLAR)).value())
                        .isEqualTo("void (p.Outer$In)"),
                () -> assertSignature(
                        "()Ljava/util/List<TT;>.In<TU;>.Deep;",
                        null,
                        "java.util.List<T>.In<U>.Deep ()"),
                () -> assertSignature("()V^TX;^Ljava/io/IOException;", "m",
                        "void m() throws X, java.io.IOException"));
    }

    @Test
    @DisplayName("raw formal bounds preserve every grammar-admitted shape")
    void rendersRawFormalBounds() {
        assertAll(
                () -> assertSignature("<T:Ljava/lang/Object;>(TT;)TT;", "id", "<T> T id(T)"),
                () -> assertSignature("<T::Ljava/lang/Runnable;:Ljava/io/Serializable;>()V", null,
                        "<T extends Runnable & java.io.Serializable> void ()"),
                () -> assertSignature("<T:TU;:Ljava/lang/Runnable;U:Ljava/lang/Object;>()V", null,
                        "<T extends U & Runnable, U> void ()"),
                () -> assertSignature("<T:[I>()V", null, "<T extends int[]> void ()"),
                () -> assertSignature("(Lp/a b;)V", null, "void (p.a b)"));
    }

    @Test
    @DisplayName("malformed signatures report exact first-failure spans and reasons")
    void reportsMalformedSpans() {
        final List<FailureCase> cases = List.of(
                new FailureCase("(TT;", 4, 4, "unexpected end of signature"),
                new FailureCase("(V)V", 1, 2, "`V` is only allowed as the return type"),
                new FailureCase("()[V", 3, 4, "`V` is only allowed as the return type"),
                new FailureCase("(Ljava/util/List<[V>;)V", 18, 19, "`V` is only allowed as the return type"),
                new FailureCase("()V^[I", 4, 5, "a thrown type must be a class type or a type variable"),
                new FailureCase("()VV", 3, 4, "unexpected text after the signature"),
                new FailureCase("()V^", 4, 4, "unexpected end of signature"),
                new FailureCase("<>()V", 1, 2, "expected an identifier"),
                new FailureCase("<T:>()V", 3, 4, "expected a type signature"),
                new FailureCase("<T>()V", 2, 3, "expected `:`"),
                new FailureCase("(L;)V", 2, 3, "expected an identifier"),
                new FailureCase("(Ljava//String;)V", 7, 8, "expected an identifier"),
                new FailureCase("(La>b;)V", 3, 4, "expected `.` or `;`"),
                new FailureCase("(La<Lb;><Lc;>;)V", 8, 9, "expected `.` or `;`"),
                new FailureCase("()La<Lb;><Lc;>;", 9, 10, "expected `.` or `;`"),
                new FailureCase("(La<Lb;>.c<Ld;><Le;>;)V", 15, 16, "expected `.` or `;`"),
                new FailureCase("(TT)V", 5, 5, "unexpected end of signature"),
                new FailureCase("(Ta.b;)V", 3, 4, "expected `;`"),
                new FailureCase("(Q)V", 1, 2, "expected a type signature"),
                new FailureCase("", 0, 0, "unexpected end of signature"),
                new FailureCase(" ()V", 0, 1, "expected `(`"),
                new FailureCase("(L😀<>;)V", 5, 6, "expected a type signature"),
                new FailureCase("(Q😀)V", 1, 2, "expected a type signature"),
                new FailureCase("😀", 0, 2, "expected `(`"));

        assertAll(cases.stream().map(testCase -> () -> assertFailure(testCase)));
    }

    @Test
    @DisplayName("array rank and signature length limits are enforced exactly")
    void enforcesLengthLimits() {
        final String excessiveArray = "(" + "[".repeat(256) + "I)V";
        final String maximum = "(" + "I".repeat(65_532) + ")V";
        final String excessive = maximum + "I";

        assertAll(
                () -> assertFailure(new FailureCase(
                        excessiveArray, 1, 257, "array type has more than 255 dimensions")),
                () -> assertThat(SignaturePrinter.methodSignature(maximum, null, DEFAULTS).value()).isNotNull(),
                () -> assertFailure(new FailureCase(excessive, 65_535, 65_536,
                        "a JVM signature holds at most 65,535 characters")));
    }

    @Test
    @DisplayName("failures own one private source unit and throw the diagnostic exception on demand")
    void ownsFailureSourceMap() {
        final SignatureResult<String> result = SignaturePrinter.methodSignature("(TT;", null, DEFAULTS);

        assertAll(
                () -> assertThat(result.value()).isNull(),
                () -> assertThat(result.diagnostics().codeIds()).containsExactly("AN1096"),
                () -> assertThat(result.sourceMap()).isNotNull().satisfies(sourceMap -> {
                    assertThat(sourceMap.units()).singleElement().satisfies(unit ->
                            assertThat(unit.name()).isEqualTo("<signature>"));
                }),
                () -> assertThatThrownBy(result::valueOrThrow)
                        .isInstanceOf(InvalidSignatureException.class)
                        .hasMessageStartingWith("<signature>:1:")
                        .hasMessageContaining("error[AN1096]"));
    }

    @Test
    @DisplayName("successful reads have no source map or diagnostics")
    void omitsSuccessDiagnostics() {
        final SignatureResult<String> result = SignaturePrinter.methodSignature("()V", null, DEFAULTS);

        assertAll(
                () -> assertThat(result.value()).isEqualTo("void ()"),
                () -> assertThat(result.diagnostics()).isEmpty(),
                () -> assertThat(result.sourceMap()).isNull());
    }

    @Test
    @DisplayName("hostile UTF-16 and delimiter inputs remain diagnostic values")
    void handlesHostileUtf16WithoutThrowing() {
        final List<String> inputs = List.of(
                "\uD800",
                "\uDC00",
                "\u0000",
                "﻿",
                "(Lp/\uD800;)V",
                "(Lp/\u0000;)V",
                "<".repeat(65_535));

        assertAll(inputs.stream().map(input -> () -> {
            final SignatureResult<String> result = SignaturePrinter.methodSignature(input, null, DEFAULTS);
            assertThat(result.value() == null).isEqualTo(!result.diagnostics().isEmpty());
            assertThat(result.diagnostics().codeIds()).isSubsetOf("AN1096");
        }));
    }

    @Test
    @DisplayName("pre-cancelled reads propagate cancellation")
    void propagatesCancellation() {
        final CancellationSource source = CancellationSource.create();
        source.cancel();

        assertThatThrownBy(() -> SignaturePrinter.methodSignature(
                "()V", null, DEFAULTS, source.token()))
                .isInstanceOf(de.splatgames.aether.nodes.control.CancelledException.class);
    }

    @Test
    @DisplayName("raw signature reference arguments reject null")
    void rejectsNullReferences() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() ->
                        SignaturePrinter.methodSignature(null, null, DEFAULTS)).withMessage("signature"),
                () -> assertThatNullPointerException().isThrownBy(() ->
                        SignaturePrinter.methodSignature("()V", null, null)).withMessage("options"),
                () -> assertThatNullPointerException().isThrownBy(() -> SignaturePrinter.methodSignature(
                        "()V", null, DEFAULTS, null)).withMessage("cancellation"));
    }

    /**
     * Asserts one successful raw-signature rendering.
     *
     * @param signature raw method signature
     * @param name optional method name
     * @param expected expected Java-like text
     */
    private static void assertSignature(@NotNull final String signature,
            @Nullable final String name,
            @NotNull final String expected) {
        final SignatureResult<String> result = SignaturePrinter.methodSignature(signature, name, DEFAULTS);
        assertAll(
                () -> assertThat(result.value()).isEqualTo(expected),
                () -> assertThat(result.diagnostics()).isEmpty(),
                () -> assertThat(result.sourceMap()).isNull());
    }

    /**
     * Asserts one exact malformed-signature diagnostic.
     *
     * @param testCase malformed input and expected failure
     */
    private static void assertFailure(@NotNull final FailureCase testCase) {
        final SignatureResult<String> result = SignaturePrinter.methodSignature(testCase.input(), null, DEFAULTS);
        final Diagnostic diagnostic = result.diagnostics().get(0);

        assertAll(
                () -> assertThat(result.value()).isNull(),
                () -> assertThat(result.diagnostics().codeIds()).containsExactly("AN1096"),
                () -> assertThat(diagnostic.anchorSpan()).isNotNull().satisfies(span -> {
                    assertThat(span.start()).isEqualTo(testCase.start());
                    assertThat(span.end()).isEqualTo(testCase.end());
                }),
                () -> assertThat(diagnostic.labels()).singleElement().satisfies(label ->
                        assertThat(label.message().toPlainString()).isEqualTo(testCase.reason())),
                () -> assertThat(result.sourceMap()).isNotNull());
    }

    /**
     * Holds one malformed input and its exact expected first failure.
     *
     * @param input complete malformed signature
     * @param start expected inclusive offset
     * @param end expected exclusive offset
     * @param reason expected primary-label text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record FailureCase(@NotNull String input, int start, int end, @NotNull String reason) {
    }
}
