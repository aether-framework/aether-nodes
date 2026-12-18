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

package de.splatgames.aether.nodes.wasm.type;

import de.splatgames.aether.nodes.wasm.TestHandles;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies reference shorthands, indexed spellings and deterministic hash families.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RefTypeTest {

    @Test
    @DisplayName("all twelve nullable abstract constants have exact shorthands")
    void exposesAllShorthandConstants() {
        assertAll(
                () -> assertConstant(RefType.FUNCREF, AbsHeapType.FUNC, "funcref"),
                () -> assertConstant(RefType.EXTERNREF, AbsHeapType.EXTERN, "externref"),
                () -> assertConstant(RefType.EXNREF, AbsHeapType.EXN, "exnref"),
                () -> assertConstant(RefType.ANYREF, AbsHeapType.ANY, "anyref"),
                () -> assertConstant(RefType.EQREF, AbsHeapType.EQ, "eqref"),
                () -> assertConstant(RefType.I31REF, AbsHeapType.I31, "i31ref"),
                () -> assertConstant(RefType.STRUCTREF, AbsHeapType.STRUCT, "structref"),
                () -> assertConstant(RefType.ARRAYREF, AbsHeapType.ARRAY, "arrayref"),
                () -> assertConstant(RefType.NULLREF, AbsHeapType.NONE, "nullref"),
                () -> assertConstant(RefType.NULLFUNCREF, AbsHeapType.NOFUNC, "nullfuncref"),
                () -> assertConstant(RefType.NULLEXTERNREF, AbsHeapType.NOEXTERN, "nullexternref"),
                () -> assertConstant(RefType.NULLEXNREF, AbsHeapType.NOEXN, "nullexnref"));
    }

    @Test
    @DisplayName("non-null abstract and indexed references use parenthesized text")
    void rendersGeneralReferenceForms() {
        final TypeHandle handle = TestHandles.type(3, "t");

        assertAll(
                () -> assertThat(new RefType(false, AbsHeapType.FUNC).toString()).isEqualTo("(ref func)"),
                () -> assertThat(new RefType(true, new HeapType.Indexed(handle)).toString())
                        .isEqualTo("(ref null $t)"),
                () -> assertThat(new RefType(false, new HeapType.Indexed(handle)).toString())
                        .isEqualTo("(ref $t)"));
    }

    @Test
    @DisplayName("structural equality and hashes are deterministic and distributed")
    void hasDeterministicValueSemantics() {
        final Set<Integer> hashes = new HashSet<>();
        for (final AbsHeapType type : AbsHeapType.values()) {
            hashes.add(new RefType(false, type).hashCode());
            hashes.add(new RefType(true, type).hashCode());
        }

        assertAll(
                () -> assertThat(RefType.FUNCREF).isEqualTo(new RefType(true, AbsHeapType.FUNC)),
                () -> assertThat(RefType.FUNCREF.hashCode()).isEqualTo(2_109),
                () -> assertThat(RefType.FUNCREF).isNotEqualTo(new RefType(false, AbsHeapType.FUNC)),
                () -> assertThat(hashes).hasSize(24));
    }

    @Test
    @DisplayName("reference types reject a null heap type")
    @SuppressWarnings("NullAway")
    void rejectsNullHeapType() {
        assertThatNullPointerException()
                .isThrownBy(() -> new RefType(true, null))
                .withMessage("heapType");
    }

    /**
     * Asserts one predefined nullable shorthand.
     *
     * @param reference the predefined reference value
     * @param heapType the literal expected abstract heap type
     * @param text the literal expected shorthand
     */
    private static void assertConstant(@NotNull final RefType reference, @NotNull final AbsHeapType heapType,
                                       @NotNull final String text) {
        assertAll(
                () -> assertThat(reference.nullable()).isTrue(),
                () -> assertThat(reference.heapType()).isSameAs(heapType),
                () -> assertThat(reference.toString()).isEqualTo(text));
    }
}
