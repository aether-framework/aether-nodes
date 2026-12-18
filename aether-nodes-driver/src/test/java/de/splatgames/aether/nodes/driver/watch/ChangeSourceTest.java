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

package de.splatgames.aether.nodes.driver.watch;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies validation shared by public change-source factories.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ChangeSourceTest {

    @Test
    @DisplayName("polling rejects intervals outside its supported range")
    void rejectsInvalidPollingIntervals() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ChangeSource.polling(Duration.ZERO))
                        .withMessage("polling interval must be between 1 ms and 1 h: PT0S"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ChangeSource.polling(Duration.ofHours(1).plusNanos(1)))
                        .withMessage("polling interval must be between 1 ms and 1 h: PT1H0.000000001S"));
    }

    @Test
    @DisplayName("polling rejects a null interval")
    void rejectsNullPollingInterval() {
        assertThatNullPointerException()
                .isThrownBy(() -> ChangeSource.polling(null))
                .withMessage("interval");
    }
}
