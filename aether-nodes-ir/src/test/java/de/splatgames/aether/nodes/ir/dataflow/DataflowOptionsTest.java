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

package de.splatgames.aether.nodes.ir.dataflow;

import de.splatgames.aether.nodes.control.Cancellation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable dataflow option defaults, copies and bound resolution.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DataflowOptionsTest {

    @Test
    @DisplayName("defaults are shared and expose the documented sentinels")
    void defaultsAreCanonical() {
        final DataflowOptions options = DataflowOptions.defaults();

        assertAll(
                () -> assertThat(DataflowOptions.defaults()).isSameAs(options),
                () -> assertThat(options.maxBlockVisits()).isZero(),
                () -> assertThat(options.widenAfter()).isEqualTo(3),
                () -> assertThat(options.instructionStates()).isFalse(),
                () -> assertThat(options.cancellation()).isSameAs(Cancellation.NONE),
                () -> assertThat(options.toString()).isEqualTo(
                        "DataflowOptions[maxBlockVisits=derived, widenAfter=3, instructionStates=false, "
                                + "cancellation=none]"));
    }

    @Test
    @DisplayName("with methods always return new values and leave the receiver unchanged")
    void copiesArePersistent() {
        final DataflowOptions defaults = DataflowOptions.defaults();
        final Cancellation cancellation = () -> false;
        final DataflowOptions limit = defaults.withMaxBlockVisits(5);
        final DataflowOptions derived = defaults.withDerivedMaxBlockVisits();
        final DataflowOptions widen = defaults.withWidenAfter(7);
        final DataflowOptions cancelled = defaults.withCancellation(cancellation);
        final DataflowOptions instructions = defaults.withInstructionStates(false);

        assertAll(
                () -> assertThat(limit).isNotSameAs(defaults),
                () -> assertThat(derived).isNotSameAs(defaults),
                () -> assertThat(widen).isNotSameAs(defaults),
                () -> assertThat(cancelled).isNotSameAs(defaults),
                () -> assertThat(instructions).isNotSameAs(defaults),
                () -> assertThat(defaults.maxBlockVisits()).isZero(),
                () -> assertThat(defaults.widenAfter()).isEqualTo(3),
                () -> assertThat(defaults.cancellation()).isSameAs(Cancellation.NONE),
                () -> assertThat(defaults.instructionStates()).isFalse());
    }

    @Test
    @DisplayName("invalid visit and widening bounds are rejected")
    void rejectsInvalidBounds() {
        final DataflowOptions options = DataflowOptions.defaults();

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> options.withMaxBlockVisits(0))
                        .withMessage("maxBlockVisits must be at least 1: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> options.withMaxBlockVisits(-1))
                        .withMessage("maxBlockVisits must be at least 1: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> options.withWidenAfter(0))
                        .withMessage("widenAfter must be at least 1: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> options.maxBlockVisitsFor(0))
                        .withMessage("blockCapacity must be at least 1: 0"),
                () -> assertThatNullPointerException().isThrownBy(() -> options.withCancellation(null)));
    }

    @Test
    @DisplayName("derived limits use long arithmetic and explicit limits win")
    void resolvesEffectiveLimit() {
        final DataflowOptions defaults = DataflowOptions.defaults();

        assertAll(
                () -> assertThat(defaults.maxBlockVisitsFor(1)).isEqualTo(1_000_000L),
                () -> assertThat(defaults.maxBlockVisitsFor(20_000)).isEqualTo(1_280_000L),
                () -> assertThat(defaults.maxBlockVisitsFor(Integer.MAX_VALUE - 8))
                        .isEqualTo(137_438_952_896L),
                () -> assertThat(defaults.withMaxBlockVisits(5).maxBlockVisitsFor(1_000_000)).isEqualTo(5L),
                () -> assertThat(defaults.withMaxBlockVisits(5).withDerivedMaxBlockVisits().maxBlockVisits())
                        .isZero());
    }

    @Test
    @DisplayName("configured text is bounded and does not render the token")
    void configuredTextIsBounded() {
        final Cancellation cancellation = () -> false;
        final DataflowOptions options = DataflowOptions.defaults()
                .withMaxBlockVisits(9)
                .withWidenAfter(4)
                .withInstructionStates(true)
                .withCancellation(cancellation);

        assertThat(options.toString()).isEqualTo(
                "DataflowOptions[maxBlockVisits=9, widenAfter=4, instructionStates=true, cancellation=set]");
    }
}
