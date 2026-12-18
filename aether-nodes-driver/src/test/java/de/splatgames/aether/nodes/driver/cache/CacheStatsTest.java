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

package de.splatgames.aether.nodes.driver.cache;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies cache statistics validation and representation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CacheStatsTest {

    @Test
    @DisplayName("each negative cache counter is rejected by name")
    void rejectsNegativeCounters() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new CacheStats(-1L, 0L, 0L, 0L))
                        .withMessage("hits must not be negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new CacheStats(0L, -2L, 0L, 0L))
                        .withMessage("misses must not be negative: -2"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new CacheStats(0L, 0L, -3L, 0L))
                        .withMessage("puts must not be negative: -3"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new CacheStats(0L, 0L, 0L, -4L))
                        .withMessage("corrupt must not be negative: -4"));
    }

    @Test
    @DisplayName("the record representation names all counters literally")
    void toStringIsLiteral() {
        assertThat(new CacheStats(1L, 2L, 3L, 4L).toString())
                .isEqualTo("CacheStats[hits=1, misses=2, puts=3, corrupt=4]");
    }
}
