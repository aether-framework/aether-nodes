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

package de.splatgames.aether.nodes.runtime.code;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounce variants, factories and deferred-step validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BounceTest {

    @Test
    @DisplayName("bounce remains a frozen done-or-more sum")
    void pinsPermittedVariants() {
        assertThat(Bounce.class.getPermittedSubclasses())
                .containsExactlyInAnyOrder(Bounce.Done.class, Bounce.More.class);
    }

    @Test
    @DisplayName("done factory creates a fresh completion and permits null")
    void createsDoneBounces() {
        final Bounce<String> first = Bounce.done("value");
        final Bounce<String> second = Bounce.done("value");

        assertAll(
                () -> assertThat(first).isEqualTo(new Bounce.Done<>("value")),
                () -> assertThat(first).isNotSameAs(second),
                () -> assertThat(Bounce.done(null)).isEqualTo(new Bounce.Done<>(null)));
    }

    @Test
    @DisplayName("more factory creates a fresh bounce and rejects a null step")
    void createsMoreBounces() {
        final BounceStep<Long> step = context -> Bounce.done(1L);
        final Bounce<Long> first = Bounce.more(step);
        final Bounce<Long> second = Bounce.more(step);

        assertAll(
                () -> assertThat(first).isEqualTo(new Bounce.More<>(step)),
                () -> assertThat(first).isNotSameAs(second),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Bounce.More<>(null))
                        .withMessage("next"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Bounce.more(null))
                        .withMessage("next"));
    }
}
