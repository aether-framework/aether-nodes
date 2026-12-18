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

package de.splatgames.aether.nodes.runtime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies evaluation-statistics validation and record value semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EvaluationStatsTest {

    @Test
    @DisplayName("non-negative counters and elapsed time form a structural value")
    void acceptsNonNegativeValues() {
        final EvaluationStats stats = new EvaluationStats(1L, 2, 3L, 4L, Duration.ofNanos(5L));
        assertThat(stats).isEqualTo(new EvaluationStats(1L, 2, 3L, 4L, Duration.ofNanos(5L)));
    }

    @Test
    @DisplayName("negative counters, negative elapsed time and null elapsed time are rejected")
    void rejectsInvalidValues() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new EvaluationStats(-1L, 0, 0L, 0L, Duration.ZERO))
                        .withMessage("steps must not be negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new EvaluationStats(0L, -1, 0L, 0L, Duration.ZERO)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new EvaluationStats(0L, 0, -1L, 0L, Duration.ZERO)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new EvaluationStats(0L, 0, 0L, -1L, Duration.ZERO)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new EvaluationStats(0L, 0, 0L, 0L, Duration.ofNanos(-1L))),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new EvaluationStats(0L, 0, 0L, 0L, null))
                        .withMessage("elapsed"));
    }
}
