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

package de.splatgames.aether.nodes.kit.config.schema;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable validation option factories, copies, equality, hashes, and text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ValidationOptionsTest {

    @Test
    @DisplayName("factories return shared accept-policy option sets")
    void returnsSharedFactoryValues() {
        assertAll(
                () -> assertThat(ValidationOptions.exhaustive()).isSameAs(ValidationOptions.exhaustive()),
                () -> assertThat(ValidationOptions.partial()).isSameAs(ValidationOptions.partial()),
                () -> assertThat(ValidationOptions.exhaustive().mode()).isEqualTo(ValidationMode.EXHAUSTIVE),
                () -> assertThat(ValidationOptions.partial().mode()).isEqualTo(ValidationMode.PARTIAL),
                () -> assertThat(ValidationOptions.exhaustive().unknownValues())
                        .isEqualTo(ValidationOptions.UnknownValues.ACCEPT),
                () -> assertThat(ValidationOptions.UnknownValues.values()).containsExactly(
                        ValidationOptions.UnknownValues.ACCEPT, ValidationOptions.UnknownValues.REPORT));
    }

    @Test
    @DisplayName("copy methods always return new structurally comparable instances")
    void copiesOptionsIntoNewInstances() {
        final ValidationOptions exhaustive = ValidationOptions.exhaustive();
        final ValidationOptions unchangedMode = exhaustive.withMode(ValidationMode.EXHAUSTIVE);
        final ValidationOptions unchangedUnknowns = exhaustive.withUnknownValues(
                ValidationOptions.UnknownValues.ACCEPT);
        final ValidationOptions partialReport = exhaustive
                .withMode(ValidationMode.PARTIAL)
                .withUnknownValues(ValidationOptions.UnknownValues.REPORT);

        assertAll(
                () -> assertThat(unchangedMode).isNotSameAs(exhaustive).isEqualTo(exhaustive),
                () -> assertThat(unchangedUnknowns).isNotSameAs(exhaustive).isEqualTo(exhaustive),
                () -> assertThat(partialReport).isEqualTo(ValidationOptions.partial()
                        .withUnknownValues(ValidationOptions.UnknownValues.REPORT)),
                () -> assertThat(partialReport).isNotEqualTo(exhaustive),
                () -> assertThat(exhaustive).isNotEqualTo(null).isNotEqualTo("options"));
    }

    @Test
    @DisplayName("hashes use literal enum ordinals and distinguish every combination")
    void hashesDeterministicallyAndApart() {
        final ValidationOptions exhaustiveAccept = ValidationOptions.exhaustive();
        final ValidationOptions exhaustiveReport = exhaustiveAccept
                .withUnknownValues(ValidationOptions.UnknownValues.REPORT);
        final ValidationOptions partialAccept = ValidationOptions.partial();
        final ValidationOptions partialReport = partialAccept
                .withUnknownValues(ValidationOptions.UnknownValues.REPORT);
        final Set<Integer> hashes = new HashSet<>(Set.of(
                exhaustiveAccept.hashCode(), exhaustiveReport.hashCode(),
                partialAccept.hashCode(), partialReport.hashCode()));

        assertAll(
                () -> assertThat(exhaustiveAccept.hashCode()).isZero(),
                () -> assertThat(exhaustiveReport.hashCode()).isEqualTo(1),
                () -> assertThat(partialAccept.hashCode()).isEqualTo(31),
                () -> assertThat(hashes).hasSize(4),
                () -> assertThat(exhaustiveAccept.toString())
                        .isEqualTo("ValidationOptions[EXHAUSTIVE, ACCEPT]"));
    }

    @Test
    @DisplayName("copy methods reject null with their public parameter names")
    @SuppressWarnings("NullAway")
    void rejectsNullCopies() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ValidationOptions.exhaustive().withMode(null))
                        .withMessage("mode"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ValidationOptions.exhaustive().withUnknownValues(null))
                        .withMessage("policy"));
    }
}
