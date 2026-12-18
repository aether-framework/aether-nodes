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

package de.splatgames.aether.nodes.process.exec;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded capture policy values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CapturePolicyTest {

    @Test
    @DisplayName("defaults and zero-sized count-only capture are valid")
    void supportsDefaultsAndZero() {
        final CapturePolicy defaults = CapturePolicy.defaults();
        final CapturePolicy zero = new CapturePolicy(0, 0);
        assertAll(
                () -> assertThat(defaults.headBytes()).isEqualTo(1_048_576),
                () -> assertThat(defaults.tailBytes()).isEqualTo(262_144),
                () -> assertThat(zero).isEqualTo(new CapturePolicy(0, 0)));
    }

    @Test
    @DisplayName("each buffer accepts its hard maximum")
    void acceptsMaximum() {
        assertThat(new CapturePolicy(CapturePolicy.MAX_BYTES, 0).headBytes())
                .isEqualTo(1_073_741_824);
    }

    @Test
    @DisplayName("negative and over-maximum bounds are rejected")
    void rejectsInvalidBounds() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new CapturePolicy(-1, 0))
                        .withMessageContaining("headBytes"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new CapturePolicy(0, 1_073_741_825))
                        .withMessageContaining("tailBytes"));
    }
}
