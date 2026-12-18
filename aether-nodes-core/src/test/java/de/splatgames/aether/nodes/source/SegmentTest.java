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

package de.splatgames.aether.nodes.source;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies segment invariants and one-to-one origin detection.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SegmentTest {

    @Test
    @DisplayName("role nullness is validated before numeric invariants")
    void validatesRoleFirst() {
        assertThatNullPointerException()
                .isThrownBy(() -> new Segment(-1, 0, null, null, null))
                .withMessage("role");
    }

    @Test
    @DisplayName("start length and end overflow use distinct validation messages")
    void validatesNumericRange() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Segment(-1, 1, SegmentRole.SYNTHESIZED, null, null))
                        .withMessage("segment start must not be negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Segment(0, 0, SegmentRole.SYNTHESIZED, null, null))
                        .withMessage("segment length must be positive: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Segment(
                                Integer.MAX_VALUE, 1, SegmentRole.SYNTHESIZED, null, null))
                        .withMessage("segment end exceeds 2147483647: 2147483647 + 1"));
    }

    @Test
    @DisplayName("copied roles require an equal-length origin")
    void validatesCopiedOrigins() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Segment(0, 2, SegmentRole.DEFINITION, null, null))
                        .withMessage("copied segment requires a one-to-one origin: DEFINITION"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Segment(0, 2, SegmentRole.ARGUMENT, Span.of(0, 0, 1), null))
                        .withMessage("copied segment requires a one-to-one origin: ARGUMENT"),
                () -> assertThat(new Segment(0, 2, SegmentRole.ARGUMENT, Span.of(0, 3, 5), null).end())
                        .isEqualTo(2));
    }

    @Test
    @DisplayName("equal-length synthesized anchors count as one-to-one")
    void detectsOneToOneOriginsForEveryRole() {
        assertAll(
                () -> assertThat(new Segment(
                        0, 1, SegmentRole.SYNTHESIZED, Span.of(0, 0, 1), null).isOneToOne()).isTrue(),
                () -> assertThat(new Segment(
                        0, 3, SegmentRole.SYNTHESIZED, Span.of(0, 0, 1), null).isOneToOne()).isFalse(),
                () -> assertThat(new Segment(0, 1, SegmentRole.SYNTHESIZED, null, null).isOneToOne()).isFalse());
    }
}
