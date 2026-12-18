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

package de.splatgames.aether.nodes.analysis.unify;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies unification-result validation, classification and value semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class UnifyResultTest {

    @Test
    @DisplayName("only the success variant reports unified")
    void classifiesSuccess() {
        final UnifyResult<String> unified = new UnifyResult.Unified<>();
        final UnifyResult<String> mismatch = new UnifyResult.Mismatch<>("A", "B", "A", "B");
        final UnifyResult<String> infinite = new UnifyResult.InfiniteType<>("?0", "List<?0>");
        final UnifyResult<String> tooLarge = new UnifyResult.TooLarge<>(10);

        assertAll(
                () -> assertThat(unified.isUnified()).isTrue(),
                () -> assertThat(mismatch.isUnified()).isFalse(),
                () -> assertThat(infinite.isUnified()).isFalse(),
                () -> assertThat(tooLarge.isUnified()).isFalse());
    }

    @Test
    @DisplayName("result records reject missing operands and non-positive limits")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void validatesComponents() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new UnifyResult.Mismatch<>(null, "B", "A", "B"))
                        .withMessage("expected"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new UnifyResult.Mismatch<>("A", null, "A", "B"))
                        .withMessage("found"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new UnifyResult.Mismatch<>("A", "B", null, "B"))
                        .withMessage("outerExpected"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new UnifyResult.Mismatch<>("A", "B", "A", null))
                        .withMessage("outerFound"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new UnifyResult.InfiniteType<>(null, "List<?0>"))
                        .withMessage("variable"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new UnifyResult.InfiniteType<>("?0", null))
                        .withMessage("type"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new UnifyResult.TooLarge<>(0))
                        .withMessage("limit must be positive: 0"));
    }

    @Test
    @DisplayName("result hashes distinguish differing map-key-shaped state")
    void hashesDistinguishingState() {
        final UnifyResult.Mismatch<String> first = new UnifyResult.Mismatch<>("A", "B", "X", "Y");
        final UnifyResult.Mismatch<String> second = new UnifyResult.Mismatch<>("C", "B", "X", "Y");
        final UnifyResult.TooLarge<String> one = new UnifyResult.TooLarge<>(1);
        final UnifyResult.TooLarge<String> two = new UnifyResult.TooLarge<>(2);

        assertAll(
                () -> assertThat(first.hashCode()).isNotEqualTo(second.hashCode()),
                () -> assertThat(one.hashCode()).isNotEqualTo(two.hashCode()),
                () -> assertThat(new UnifyResult.Unified<String>())
                        .isEqualTo(new UnifyResult.Unified<Integer>()));
    }
}
