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

package de.splatgames.aether.nodes.testkit.invariant;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies sequential invariant composition.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class InvariantTest {

    @Test
    @DisplayName("composition runs both checks in order")
    void compositionRunsInOrder() throws Exception {
        final List<String> calls = new ArrayList<>();
        final Invariant<String> first = input -> calls.add("first");
        final Invariant<String> second = input -> calls.add("second");

        first.and(second).check("input");

        assertThat(calls).containsExactly("first", "second");
    }

    @Test
    @DisplayName("composition stops after the first failure")
    void compositionShortCircuits() {
        final List<String> calls = new ArrayList<>();
        final InvariantViolation failure = new InvariantViolation("first", "failed", "input");
        final Invariant<String> first = input -> {
            calls.add("first");
            throw failure;
        };
        final Invariant<String> second = input -> calls.add("second");

        assertThatThrownBy(() -> first.and(second).check("input")).isSameAs(failure);
        assertThat(calls).containsExactly("first");
    }

    @Test
    @DisplayName("composition rejects a null second invariant immediately")
    void compositionRejectsNull() {
        final Invariant<String> invariant = input -> { };

        assertThatNullPointerException()
                .isThrownBy(() -> invariant.and(null))
                .withMessage("other");
    }

    @Test
    @DisplayName("composed checks reject null input before either property runs")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void compositeRejectsNullInput() {
        final List<String> calls = new ArrayList<>();
        final Invariant<String> invariant = input -> calls.add(input);

        assertThatNullPointerException()
                .isThrownBy(() -> invariant.and(invariant).check(null))
                .withMessage("input");
        assertThat(calls).isEmpty();
    }
}
