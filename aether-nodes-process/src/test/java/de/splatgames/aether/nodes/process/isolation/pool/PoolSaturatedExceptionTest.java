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

package de.splatgames.aether.nodes.process.isolation.pool;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.RejectedExecutionException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the queue-saturation exception range, accessor, type, and stable message.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PoolSaturatedExceptionTest {

    @Test
    @DisplayName("saturation reports the configured queue bound")
    void exposesQueueBound() {
        final PoolSaturatedException failure = new PoolSaturatedException(1_024);

        assertAll(
                () -> assertThat(failure).isInstanceOf(RejectedExecutionException.class),
                () -> assertThat(failure.maxQueued()).isEqualTo(1_024),
                () -> assertThat(failure).hasMessage(
                        "the worker pool queue is full: 1024 tasks are already waiting"));
    }

    @Test
    @DisplayName("saturation accepts range boundaries and rejects values outside them")
    void validatesQueueBound() {
        assertAll(
                () -> assertThat(new PoolSaturatedException(0).maxQueued()).isZero(),
                () -> assertThat(new PoolSaturatedException(1_000_000).maxQueued()).isEqualTo(1_000_000),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new PoolSaturatedException(-1)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new PoolSaturatedException(1_000_001)));
    }
}
