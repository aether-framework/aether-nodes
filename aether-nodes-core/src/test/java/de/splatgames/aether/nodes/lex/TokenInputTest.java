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

package de.splatgames.aether.nodes.lex;

import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies defaults on a minimal eight-method token-input implementation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenInputTest {

    @Test
    @DisplayName("default methods derive kind id and exact text equality")
    void derivesKindIdAndTextEquality() {
        final TokenInput input = new MinimalInput();

        assertAll(
                () -> assertThat(input.kindId(0)).isEqualTo(LexKind.KINDS.kind(LexKind.IDENT).id()),
                () -> assertThat(input.textEquals(0, "x")).isTrue(),
                () -> assertThat(input.textEquals(0, "")).isFalse(),
                () -> assertThat(input.textEquals(0, "xx")).isFalse(),
                () -> assertThatNullPointerException().isThrownBy(() -> input.textEquals(0, null))
                        .withMessage("expected"));
    }

    @Test
    @DisplayName("minimal implementations default to non-contiguous and diagnostic-free")
    void suppliesConservativeDefaults() {
        final TokenInput input = new MinimalInput();

        assertAll(
                () -> assertThat(input.isContiguous()).isFalse(),
                () -> assertThat(input.diagnostics()).isEmpty(),
                () -> assertThat(input.diagnostics()).isUnmodifiable());
    }

    /**
     * Implements only the eight required token-input operations.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MinimalInput implements TokenInput {

        /**
         * Creates the fixture.
         */
        private MinimalInput() {
        }

        /**
         * Returns the fixture vocabulary.
         *
         * @return the lexer-test vocabulary
         */
        @NotNull
        @Override
        public Vocabulary vocabulary() {
            return LexKind.KINDS.vocabulary();
        }

        /**
         * Returns the identifier and EOF count.
         *
         * @return two
         */
        @Override
        public int size() {
            return 2;
        }

        /**
         * Returns the identifier or EOF kind.
         *
         * @param index the fixture index
         * @return the mapped kind
         * @throws IndexOutOfBoundsException if {@code index} is not zero or one
         */
        @NotNull
        @Override
        public SyntaxKind kind(final int index) {
            Objects.checkIndex(index, 2);
            return index == 0 ? LexKind.KINDS.kind(LexKind.IDENT) : LexKind.KINDS.kind(LexKind.EOF);
        }

        /**
         * Returns no flags.
         *
         * @param index the fixture index
         * @return zero
         * @throws IndexOutOfBoundsException if {@code index} is not zero or one
         */
        @Override
        public int flags(final int index) {
            Objects.checkIndex(index, 2);
            return 0;
        }

        /**
         * Returns source unit zero.
         *
         * @param index the fixture index
         * @return zero
         * @throws IndexOutOfBoundsException if {@code index} is not zero or one
         */
        @Override
        public int unitId(final int index) {
            Objects.checkIndex(index, 2);
            return 0;
        }

        /**
         * Returns token starts zero and one.
         *
         * @param index the fixture index
         * @return the fixture start
         * @throws IndexOutOfBoundsException if {@code index} is not zero or one
         */
        @Override
        public int start(final int index) {
            Objects.checkIndex(index, 2);
            return index;
        }

        /**
         * Returns identifier end one and EOF end one.
         *
         * @param index the fixture index
         * @return one
         * @throws IndexOutOfBoundsException if {@code index} is not zero or one
         */
        @Override
        public int end(final int index) {
            Objects.checkIndex(index, 2);
            return 1;
        }

        /**
         * Returns the identifier spelling or empty EOF spelling.
         *
         * @param index the fixture index
         * @return {@code x} or the empty string
         * @throws IndexOutOfBoundsException if {@code index} is not zero or one
         */
        @NotNull
        @Override
        public String text(final int index) {
            Objects.checkIndex(index, 2);
            return index == 0 ? "x" : "";
        }
    }
}
