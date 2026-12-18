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

package de.splatgames.aether.nodes.tree.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies bounded cancellation polling and overflow handling in {@link StepCounter}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StepCounterTest {

    @Test
    @DisplayName("polls cancellation exactly after every 1,024 steps")
    void pollsAtFixedInterval() {
        final AtomicInteger polls = new AtomicInteger();
        final StepCounter counter = new StepCounter(() -> {
            polls.incrementAndGet();
            return false;
        }, "test");

        for (int index = 0; index < 1_023; index++) {
            counter.step();
        }
        assertThat(polls).hasValue(0);
        counter.step();
        assertThat(polls).hasValue(1);
        for (int index = 0; index < 1_024; index++) {
            counter.step();
        }

        assertThat(polls).hasValue(2);
        assertThat(counter.count()).isEqualTo(2_048);
    }

    @Test
    @DisplayName("propagates cancellation from the first interval poll after a request")
    void propagatesCancellationAtPoll() {
        final StepCounter counter = new StepCounter(() -> true, "test");

        for (int index = 0; index < 1_023; index++) {
            counter.step();
        }

        assertThatThrownBy(counter::step).isSameAs(CancelledException.shared());
        assertThat(counter.count()).isEqualTo(1_024);
    }

    @Test
    @DisplayName("rejects a step beyond the integer visit limit with the operation name")
    void rejectsCounterOverflow() {
        final StepCounter counter = new StepCounter(Cancellation.NONE, "record dump", Integer.MAX_VALUE);

        assertThatThrownBy(counter::step)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("the record dump operation visited more than 2147483647 nodes");
    }

    @Test
    @DisplayName("rejects null constructor arguments and a negative test-seam count")
    void rejectsInvalidConstruction() {
        assertThatNullPointerException()
                .isThrownBy(() -> new StepCounter(null, "test"))
                .withMessage("cancellation");
        assertThatNullPointerException()
                .isThrownBy(() -> new StepCounter(Cancellation.NONE, null))
                .withMessage("operation");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new StepCounter(Cancellation.NONE, "test", -1))
                .withMessageContaining("initialCount -1");
    }
}
