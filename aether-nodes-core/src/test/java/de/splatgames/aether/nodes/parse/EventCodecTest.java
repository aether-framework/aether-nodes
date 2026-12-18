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

package de.splatgames.aether.nodes.parse;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies compact event packing boundaries and round trips.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EventCodecTest {

    @Test
    @DisplayName("all four event forms round trip at their supported boundaries and stay non-negative")
    void roundTripsBoundaries() {
        final long start = EventCodec.start(65_536, Integer.MAX_VALUE);
        final long finish = EventCodec.finishEvent();
        final long token = EventCodec.token(65_534, 255);
        final long error = EventCodec.error(Integer.MAX_VALUE);

        assertAll(
                () -> assertThat(EventCodec.tag(start)).isZero(),
                () -> assertThat(EventCodec.kindField(start)).isEqualTo(65_536),
                () -> assertThat(EventCodec.low(start)).isEqualTo(Integer.MAX_VALUE),
                () -> assertThat(EventCodec.tag(finish)).isEqualTo(1),
                () -> assertThat(EventCodec.tag(token)).isEqualTo(2),
                () -> assertThat(EventCodec.kindField(token)).isEqualTo(65_534),
                () -> assertThat(EventCodec.count(token)).isEqualTo(255),
                () -> assertThat(EventCodec.tag(error)).isEqualTo(3),
                () -> assertThat(EventCodec.low(error)).isEqualTo(Integer.MAX_VALUE),
                () -> assertThat(start).isNotNegative(),
                () -> assertThat(finish).isNotNegative(),
                () -> assertThat(token).isNotNegative(),
                () -> assertThat(error).isNotNegative());
    }

    @Test
    @DisplayName("packing rejects negative and unrepresentable fields")
    void rejectsInvalidFields() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> EventCodec.start(-1, 0)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> EventCodec.start(0, -1)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> EventCodec.token(-1, 1)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> EventCodec.token(0, 0)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> EventCodec.token(0, 256)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> EventCodec.error(-1)));
    }
}
