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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies copied function signatures, bottom rejection, text forms and deterministic hashes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FuncTypeTest {

    @Test
    @DisplayName("constructor copies both source lists and exposes unmodifiable values")
    void copiesAndProtectsLists() {
        final List<ValType> params = new ArrayList<>(List.of(NumType.I32));
        final List<ValType> results = new ArrayList<>(List.of(NumType.I64));
        final FuncType type = new FuncType(params, results);

        params.add(NumType.F32);
        results.clear();

        assertAll(
                () -> assertThat(type.params()).containsExactly(NumType.I32),
                () -> assertThat(type.results()).containsExactly(NumType.I64),
                () -> assertThatThrownBy(() -> type.params().add(NumType.F32))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> type.results().clear())
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("constructor validates the copied snapshot rather than rereading a changing source")
    void validatesCopiedSnapshot() {
        final FuncType type = new FuncType(new ChangingList(), List.of());

        assertThat(type.params()).containsExactly(NumType.I32);
    }

    @Test
    @DisplayName("copy and validation use iteration rather than indexed list reads")
    void acceptsIterationOnlyLists() {
        final FuncType type = new FuncType(
                new IterationOnlyList<>(List.of(NumType.I32, NumType.I64)),
                new IterationOnlyList<>(List.of(NumType.F32)));

        assertAll(
                () -> assertThat(type.params()).containsExactly(NumType.I32, NumType.I64),
                () -> assertThat(type.results()).containsExactly(NumType.F32));
    }

    @Test
    @DisplayName("bottom is rejected from parameters and results with its zero-based index")
    void rejectsBottom() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new FuncType(
                                List.of(NumType.I32, NumType.I64, ValType.Bottom.INSTANCE), List.of()))
                        .withMessage("function type parameter 2 is the stack-only bottom type"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new FuncType(List.of(), List.of(ValType.Bottom.INSTANCE)))
                        .withMessage("function type result 0 is the stack-only bottom type"));
    }

    @Test
    @DisplayName("null lists and elements are rejected")
    @SuppressWarnings("NullAway")
    void rejectsNulls() {
        final List<ValType> nullElement = new ArrayList<>();
        nullElement.add(null);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> new FuncType(null, List.of())),
                () -> assertThatNullPointerException().isThrownBy(() -> new FuncType(List.of(), null)),
                () -> assertThatNullPointerException().isThrownBy(() -> new FuncType(nullElement, List.of())));
    }

    @Test
    @DisplayName("empty and factory values have structural equality")
    void exposesFactories() {
        assertAll(
                () -> assertThat(FuncType.empty()).isSameAs(FuncType.empty()),
                () -> assertThat(FuncType.empty()).isEqualTo(FuncType.of(List.of(), List.of())),
                () -> assertThat(FuncType.of(List.of(NumType.I32), List.of(NumType.I64)))
                        .isEqualTo(new FuncType(List.of(NumType.I32), List.of(NumType.I64))));
    }

    @Test
    @DisplayName("text covers empty, parameter, result and combined function shapes")
    void rendersTextShapes() {
        assertAll(
                () -> assertThat(FuncType.empty().toString()).isEqualTo("(func)"),
                () -> assertThat(FuncType.of(List.of(NumType.I32, NumType.I64), List.of()).toString())
                        .isEqualTo("(func (param i32 i64))"),
                () -> assertThat(FuncType.of(List.of(), List.of(NumType.F32)).toString())
                        .isEqualTo("(func (result f32))"),
                () -> assertThat(FuncType.of(List.of(NumType.I32), List.of(NumType.I32, NumType.I32)).toString())
                        .isEqualTo("(func (param i32) (result i32 i32))"));
    }

    @Test
    @DisplayName("hashes are pinned and distributed across scalar signatures")
    void hashesDeterministicallyAndApart() {
        final Set<Integer> hashes = new HashSet<>();
        for (final NumType parameter : NumType.values()) {
            for (final NumType result : NumType.values()) {
                hashes.add(FuncType.of(List.of(parameter), List.of(result)).hashCode());
            }
        }

        assertAll(
                () -> assertThat(FuncType.of(List.of(NumType.I32), List.of()).hashCode()).isEqualTo(1_458),
                () -> assertThat(hashes).hasSize(16));
    }

    @Test
    @DisplayName("function types belong to the exhaustive composite hierarchy")
    void implementsCompositeType() {
        assertThat((CompositeType) FuncType.empty()).isInstanceOf(FuncType.class);
    }

    /**
     * Changes after its first element read to catch validation-before-copy implementations.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ChangingList extends AbstractList<ValType> {

        /**
         * Number of source reads so far.
         */
        private int reads;

        /**
         * Creates the one-element changing fixture.
         */
        private ChangingList() {
        }

        /**
         * Returns a valid type once and bottom on any later source read.
         *
         * @param index the only valid index
         * @return {@link NumType#I32} on the first read, then {@link ValType.Bottom#INSTANCE}
         * @throws IndexOutOfBoundsException if {@code index} is not zero
         */
        @NotNull
        @Override
        public ValType get(final int index) {
            if (index != 0) {
                throw new IndexOutOfBoundsException(index);
            }
            return this.reads++ == 0 ? NumType.I32 : ValType.Bottom.INSTANCE;
        }

        /**
         * Returns the fixed one-element size.
         *
         * @return one
         */
        @Override
        public int size() {
            return 1;
        }
    }
}
