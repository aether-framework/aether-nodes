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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.kit.jvmsig.model.JvmType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.classfile.MethodSignature;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Compares the iterative reader with the JDK class-file signature parser on fixed grammar shapes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SignatureReaderDifferentialTest {

    @Test
    @DisplayName("accepted signatures reproduce the JDK parser's signature text")
    void matchesJdkForAcceptedInputs() {
        final List<String> signatures = List.of(
                "()V",
                "(BCDFIJSZ)V",
                "([I[[Ljava/lang/String;)Ljava/util/List;",
                "<T:Ljava/lang/Object;>(TT;)TT;",
                "<T:TU;:Ljava/lang/Runnable;>()V",
                "<T::TU;>()V",
                "<T::Ljava/lang/Runnable;:Ljava/io/Serializable;>()V",
                "<T:Ljava/lang/Object;T:Ljava/lang/Object;>()V",
                "<1:Ljava/lang/Object;>()V",
                "<T:[I>()V",
                "(Ljava/util/List<*>;Ljava/util/List<+Ljava/lang/Number;>;)V",
                "(Lp/a b;)V",
                "(Lp/\u0000;)V",
                "(Lp/A$;)V",
                "()V^TX;^Ljava/io/IOException;",
                "(Lp/Outer<TA;>.In<TB;>;)V",
                "()Ljava/util/List<TT;>.In<TU;>.Deep;",
                "()I^TX;",
                "(" + "[".repeat(255) + "I)V");

        assertAll(signatures.stream().map(signature -> () -> {
            final ReadResult read = SignatureReader.read(signature, Cancellation.NONE);
            assertThat(read.failure()).isNull();
            assertThat(signatureString(read.method())).isEqualTo(
                    MethodSignature.parseFrom(signature).signatureString());
        }));
    }

    @Test
    @DisplayName("non-generic member suffix folding is the documented model difference")
    void foldsNonGenericMemberSuffixes() {
        final ReadResult read = SignatureReader.read("(Lp/Outer.In;)V", Cancellation.NONE);

        assertAll(
                () -> assertThat(read.failure()).isNull(),
                () -> assertThat(signatureString(read.method())).isEqualTo("(Lp/Outer$In;)V"),
                () -> assertThat(MethodSignature.parseFrom("(Lp/Outer.In;)V").signatureString())
                        .isEqualTo("(Lp/Outer.In;)V"));
    }

    @Test
    @DisplayName("malformed corpus inputs are rejected by both parsers")
    void matchesJdkForRejectedInputs() {
        final List<String> signatures = List.of(
                "",
                "(",
                ")V",
                " ()V",
                "()V ",
                "(Q)V",
                "(TT;",
                "(T;)V",
                "(Ta.b;)V",
                "(Ta/b;)V",
                "<>()V",
                "<T:>()V",
                "<T:I>()V",
                "(L;)V",
                "(Ljava//String;)V",
                "(L/a;)V",
                "(La/;)V",
                "(La<b;)V",
                "(La>b;)V",
                "(La:b;)V",
                "(La<Lb;><Lc;>;)V",
                "()La<Lb;><Lc;>;",
                "(La<Lb;>.c<Ld;><Le;>;)V",
                "(Ljava/util/List<>;)V",
                "(Ljava/util/List<+*>;)V",
                "(Lp/Outer<TA;>.;)V",
                "(TT)V",
                "()V^",
                "()V^[I",
                "()VV",
                "([)V",
                "(" + "[".repeat(256) + "I)V",
                "(" + "[".repeat(300) + "I)V");

        assertAll(signatures.stream().map(signature -> () -> {
            assertThat(SignatureReader.read(signature, Cancellation.NONE).failure()).isNotNull();
            assertThatIllegalArgumentException().isThrownBy(() -> MethodSignature.parseFrom(signature));
        }));
    }

    @Test
    @DisplayName("reader is stricter than the JDK about void outside the result")
    void rejectsJdkVoidExtension() {
        assertAll(
                () -> assertThat(SignatureReader.read("(V)V", Cancellation.NONE).failure())
                        .isEqualTo(new ReadFailure(1, 2, "`V` is only allowed as the return type")),
                () -> assertThat(MethodSignature.parseFrom("(V)V").signatureString()).isEqualTo("(V)V"),
                () -> assertThat(SignatureReader.read("()[V", Cancellation.NONE).failure())
                        .isEqualTo(new ReadFailure(3, 4, "`V` is only allowed as the return type")),
                () -> assertThat(MethodSignature.parseFrom("()[V").signatureString()).isEqualTo("()[V"));
    }

    @Test
    @DisplayName("reader rejects every documented JDK void-position extension")
    void rejectsAllJdkVoidExtensions() {
        final List<String> signatures = List.of(
                "([V)V",
                "(Ljava/util/List<[V>;)V",
                "<T:[V>()V");

        assertAll(signatures.stream().map(signature -> () -> {
            assertThat(SignatureReader.read(signature, Cancellation.NONE).failure()).isNotNull();
            assertThat(MethodSignature.parseFrom(signature).signatureString()).isEqualTo(signature);
        }));
    }

    /**
     * Reconstructs a method signature from the package-private reader model.
     *
     * @param method parsed method
     * @return complete signature text
     */
    @NotNull
    private static String signatureString(@NotNull final ReadMethod method) {
        final StringBuilder text = new StringBuilder();
        if (!method.typeParameters().isEmpty()) {
            text.append('<');
            for (final ReadTypeParameter parameter : method.typeParameters()) {
                text.append(parameter.name()).append(':');
                if (parameter.classBound() != null) {
                    text.append(parameter.classBound().signatureString());
                }
                for (final JvmType bound : parameter.interfaceBounds()) {
                    text.append(':').append(bound.signatureString());
                }
            }
            text.append('>');
        }
        text.append('(');
        for (final JvmType parameter : method.parameters()) {
            text.append(parameter.signatureString());
        }
        text.append(')').append(method.result().signatureString());
        for (final JvmType exception : method.exceptions()) {
            text.append('^').append(exception.signatureString());
        }
        return text.toString();
    }
}
