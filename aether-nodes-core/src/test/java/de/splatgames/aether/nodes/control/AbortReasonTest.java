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

package de.splatgames.aether.nodes.control;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.Serial;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies abort-reason conversion, validation and structural value semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AbortReasonTest {

    @Test
    @DisplayName("cancelled reasons have component-less record semantics")
    void cancelledReasonsHaveComponentlessSemantics() {
        final AbortReason.Cancelled first = new AbortReason.Cancelled();
        final AbortReason.Cancelled second = new AbortReason.Cancelled();

        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first.hashCode()).isZero(),
                () -> assertThat(second.hashCode()).isZero(),
                () -> assertThat(first.toString()).isEqualTo("Cancelled[]"));
    }

    @Test
    @DisplayName("limit reasons retain all supplied components")
    void limitReasonsRetainComponents() {
        final AbortReason.LimitExceeded reason = new AbortReason.LimitExceeded("steps", 1_024L, "expansion");

        assertAll(
                () -> assertThat(reason.limit()).isEqualTo("steps"),
                () -> assertThat(reason.maximum()).isEqualTo(1_024L),
                () -> assertThat(reason.label()).isEqualTo("expansion"),
                () -> assertThat(new AbortReason.LimitExceeded("steps", 1L, null).label()).isNull(),
                () -> assertThat(new AbortReason.LimitExceeded("steps", 1L, "").label()).isEmpty());
    }

    @Test
    @DisplayName("limit reasons reject a null machine name by component name")
    void limitReasonsRejectNullName() {
        assertThatNullPointerException()
                .isThrownBy(() -> new AbortReason.LimitExceeded(null, 1L, null))
                .withMessage("limit");
    }

    @Test
    @DisplayName("limit reasons reject blank machine names")
    void limitReasonsRejectBlankNames() {
        for (final String limit : List.of("", "  ")) {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> new AbortReason.LimitExceeded(limit, 1L, null))
                    .withMessage("limit must not be blank");
        }
    }

    @Test
    @DisplayName("limit reasons reject negative maxima and accept both non-negative extremes")
    void limitReasonsValidateMaximum() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new AbortReason.LimitExceeded("steps", -1L, null))
                        .withMessage("maximum must not be negative: -1"),
                () -> assertThat(new AbortReason.LimitExceeded("steps", 0L, null).maximum()).isZero(),
                () -> assertThat(new AbortReason.LimitExceeded("steps", Long.MAX_VALUE, null).maximum())
                        .isEqualTo(Long.MAX_VALUE));
    }

    @Test
    @DisplayName("cancellation conversion discards instance type and message")
    void convertsEveryCancellationToTheSameValue() {
        final AbortReason shared = AbortReason.of(CancelledException.shared());
        final AbortReason reasoned = AbortReason.of(new ReasonedCancellation());

        assertAll(
                () -> assertThat(shared).isEqualTo(new AbortReason.Cancelled()),
                () -> assertThat(reasoned).isEqualTo(new AbortReason.Cancelled()),
                () -> assertThat(shared).isEqualTo(reasoned));
    }

    @Test
    @DisplayName("budget conversion uses stable names for every dimension")
    void convertsEveryBudgetDimension() {
        assertAll(
                () -> assertThat(convert(BudgetDimension.STEPS, 2L, "work"))
                        .isEqualTo(new AbortReason.LimitExceeded("steps", 2L, "work")),
                () -> assertThat(convert(BudgetDimension.DEPTH, 3L, null))
                        .isEqualTo(new AbortReason.LimitExceeded("depth", 3L, null)),
                () -> assertThat(convert(BudgetDimension.SIZE, 4L, ""))
                        .isEqualTo(new AbortReason.LimitExceeded("size", 4L, "")),
                () -> assertThat(convert(BudgetDimension.TIME, 2_000L, "run"))
                        .isEqualTo(new AbortReason.LimitExceeded("time", 2_000L, "run")));
    }

    @Test
    @DisplayName("conversion rejects null by parameter name")
    void conversionRejectsNull() {
        assertThatNullPointerException().isThrownBy(() -> AbortReason.of(null)).withMessage("exception");
    }

    @Test
    @DisplayName("repeated conversions are equal and independently allocated")
    void conversionIsDeterministic() {
        final BudgetExceededException exception =
                new BudgetExceededException(BudgetDimension.STEPS, 1_024L, "expansion");
        final AbortReason first = AbortReason.of(exception);
        final AbortReason second = AbortReason.of(exception);

        assertThat(first).isEqualTo(second).isNotSameAs(second);
    }

    @Test
    @DisplayName("maximum values distribute limit-reason hashes")
    void maximaDistributeHashes() {
        final Set<Integer> hashes = new HashSet<>();
        for (long maximum = 1L; maximum <= 64L; maximum++) {
            hashes.add(new AbortReason.LimitExceeded("steps", maximum, null).hashCode());
        }

        assertThat(hashes).hasSize(64);
    }

    @Test
    @DisplayName("dimension names distribute limit-reason hashes")
    void limitNamesDistributeHashes() {
        final Set<Integer> hashes = new HashSet<>();
        for (final String limit : List.of("steps", "depth", "size", "time")) {
            hashes.add(new AbortReason.LimitExceeded(limit, 1L, null).hashCode());
        }

        assertThat(hashes).hasSize(4);
    }

    /**
     * Converts a literal budget exception for a dimension-mapping assertion.
     *
     * @param dimension the exhausted dimension
     * @param maximum the configured limit
     * @param label the optional operation label
     * @return the converted reason
     */
    @NotNull
    private static AbortReason convert(@NotNull final BudgetDimension dimension, final long maximum,
                                       @Nullable final String label) {
        return AbortReason.of(new BudgetExceededException(dimension, maximum, label));
    }

    /**
     * Supplies a module-style cancellation subtype whose details must not cross the value boundary.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ReasonedCancellation extends CancelledException {

        /**
         * Serialization id for the test-only cancellation subtype.
         */
        @Serial
        private static final long serialVersionUID = 1L;

        /**
         * Creates a stackless reason-carrying cancellation.
         */
        private ReasonedCancellation() {
            super("module-specific cancellation", false);
        }
    }
}
