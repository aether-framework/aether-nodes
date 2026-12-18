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
import de.splatgames.aether.nodes.kit.jvmsig.model.ClassType;
import de.splatgames.aether.nodes.kit.jvmsig.model.PrimitiveType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.constant.ClassDesc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies package-private iterative method-signature reading.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SignatureReaderTest {

    @Test
    @DisplayName("non-generic member suffixes fold into flat binary names")
    void foldsNonGenericMembers() {
        final ReadMethod dotted = success("(La.b;)V");
        final ReadMethod qualified = success("(Lp/Outer.In;)V");

        assertAll(
                () -> assertThat(dotted.parameters()).containsExactly(
                        ClassType.of(ClassDesc.ofDescriptor("La$b;"))),
                () -> assertThat(qualified.parameters()).containsExactly(
                        ClassType.of(ClassDesc.ofDescriptor("Lp/Outer$In;"))),
                () -> assertThat(dotted.result()).isSameAs(PrimitiveType.VOID));
    }

    @Test
    @DisplayName("generic member suffixes retain their outer model")
    void retainsGenericOuters() {
        final ReadMethod method = success("(Lp/Outer<TA;>.In<TB;>;)V");
        final ClassType inner = (ClassType) method.parameters().getFirst();

        assertAll(
                () -> assertThat(inner.descriptorString()).isEqualTo("Lp/Outer$In;"),
                () -> assertThat(inner.signatureString()).isEqualTo("Lp/Outer<TA;>.In<TB;>;"),
                () -> assertThat(inner.outer()).isNotNull()
                        .extracting(ClassType::descriptorString).isEqualTo("Lp/Outer;"));
    }

    @Test
    @DisplayName("reader preserves unusual formal bounds and throws types")
    void preservesReaderOnlyShapes() {
        final ReadMethod method = success("<T:TU;:Ljava/lang/Runnable;U:[I>()V^TT;");

        assertAll(
                () -> assertThat(method.typeParameters()).hasSize(2),
                () -> assertThat(method.typeParameters().get(0).name()).isEqualTo("T"),
                () -> assertThat(method.typeParameters().get(0).classBound()).isNotNull()
                        .extracting(type -> type.signatureString()).isEqualTo("TU;"),
                () -> assertThat(method.typeParameters().get(0).interfaceBounds())
                        .extracting(type -> type.signatureString()).containsExactly("Ljava/lang/Runnable;"),
                () -> assertThat(method.typeParameters().get(1).classBound()).isNotNull()
                        .extracting(type -> type.signatureString()).isEqualTo("[I"),
                () -> assertThat(method.exceptions()).extracting(type -> type.signatureString())
                        .containsExactly("TT;"));
    }

    @Test
    @DisplayName("failure records contain the exact first malformed range")
    void returnsExactFailures() {
        final ReadResult end = SignatureReader.read("(TT;", Cancellation.NONE);
        final ReadResult voidParameter = SignatureReader.read("(V)V", Cancellation.NONE);
        final ReadResult excessiveArray = SignatureReader.read(
                "(" + "[".repeat(256) + "I)V", Cancellation.NONE);

        assertAll(
                () -> assertFailure(end, 4, 4, "unexpected end of signature"),
                () -> assertFailure(voidParameter, 1, 2, "`V` is only allowed as the return type"),
                () -> assertFailure(excessiveArray, 1, 257,
                        "array type has more than 255 dimensions"));
    }

    @Test
    @DisplayName("reader references reject null")
    void rejectsNullReferences() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() ->
                        SignatureReader.read(null, Cancellation.NONE)).withMessage("input"),
                () -> assertThatNullPointerException().isThrownBy(() ->
                        SignatureReader.read("()V", null)).withMessage("cancellation"));
    }

    /**
     * Reads one expected-success input.
     *
     * @param signature method signature
     * @return parsed method model
     */
    @NotNull
    private static ReadMethod success(@NotNull final String signature) {
        final ReadResult result = SignatureReader.read(signature, Cancellation.NONE);
        assertThat(result.failure()).isNull();
        return result.method();
    }

    /**
     * Asserts one failure record.
     *
     * @param result failed read
     * @param start expected start
     * @param end expected end
     * @param reason expected reason
     */
    private static void assertFailure(@NotNull final ReadResult result,
            final int start,
            final int end,
            @NotNull final String reason) {
        assertAll(
                () -> assertThat(result.method()).isNull(),
                () -> assertThat(result.failure()).isEqualTo(new ReadFailure(start, end, reason)));
    }
}
