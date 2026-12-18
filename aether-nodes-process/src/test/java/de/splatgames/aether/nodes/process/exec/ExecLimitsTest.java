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

import java.time.Duration;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable execution limits and their duration validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExecLimitsTest {

    @Test
    @DisplayName("defaults match the published finite limits")
    void hasPublishedDefaults() {
        final ExecLimits limits = ExecLimits.defaults();
        assertAll(
                () -> assertThat(limits.timeout()).isEqualTo(Duration.ofSeconds(60)),
                () -> assertThat(limits.killGrace()).isEqualTo(Duration.ofSeconds(2)),
                () -> assertThat(limits.killWait()).isEqualTo(Duration.ofSeconds(2)),
                () -> assertThat(limits.drainGrace()).isEqualTo(Duration.ofMillis(250)),
                () -> assertThat(limits.capture()).isEqualTo(new CapturePolicy(1_048_576, 262_144)),
                () -> assertThat(limits.maxOutputBytes()).isEqualTo(268_435_456L),
                () -> assertThat(limits.toString()).isEqualTo(
                        "ExecLimits[timeout=60 s, killGrace=2 s, killWait=2 s, drainGrace=250 ms, "
                                + "capture=1048576+262144, maxOutputBytes=268435456]"));
    }

    @Test
    @DisplayName("withers return new values and leave the receiver unchanged")
    void withersAreImmutable() {
        final ExecLimits original = ExecLimits.defaults();
        final ExecLimits changed = original
                .withTimeout(null)
                .withKillGrace(Duration.ZERO)
                .withKillWait(Duration.ofMillis(3))
                .withDrainGrace(Duration.ofMillis(4))
                .withCapture(new CapturePolicy(5, 6))
                .withMaxOutputBytes(7);
        assertAll(
                () -> assertThat(changed).isNotSameAs(original),
                () -> assertThat(original).isEqualTo(ExecLimits.defaults()),
                () -> assertThat(changed.timeout()).isNull(),
                () -> assertThat(changed.toString()).isEqualTo(
                        "ExecLimits[timeout=none, killGrace=0 s, killWait=3 ms, drainGrace=4 ms, "
                                + "capture=5+6, maxOutputBytes=7]"));
    }

    @Test
    @DisplayName("invalid duration and output bounds are rejected")
    void rejectsInvalidBounds() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ExecLimits.defaults().withTimeout(Duration.ZERO))
                        .withMessageContaining("timeout"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ExecLimits.defaults().withTimeout(Duration.ofMillis(-1)))
                        .withMessageContaining("timeout"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ExecLimits.defaults().withKillGrace(Duration.ofSeconds(Long.MAX_VALUE)))
                        .withMessageContaining("nanoseconds"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ExecLimits.defaults().withMaxOutputBytes(-2))
                        .withMessageContaining("-2"),
                () -> assertThat(ExecLimits.defaults().withMaxOutputBytes(-1).maxOutputBytes()).isEqualTo(-1),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ExecLimits.defaults().withCapture(null))
                        .withMessage("capture"));
    }

    @Test
    @DisplayName("equal values hash equally and distinct timeouts hash apart")
    void hasUsefulValueHashing() {
        final ExecLimits first = ExecLimits.defaults().withTimeout(Duration.ofMillis(123));
        final ExecLimits second = ExecLimits.defaults().withTimeout(Duration.ofMillis(123));
        final Set<Integer> hashes = new HashSet<>();
        for (int index = 1; index <= 100; index++) {
            hashes.add(ExecLimits.defaults().withTimeout(Duration.ofMillis(index)).hashCode());
        }
        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first.hashCode()).isEqualTo(second.hashCode()),
                () -> assertThat(hashes).hasSizeGreaterThan(90));
    }
}
