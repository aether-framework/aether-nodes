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

package de.splatgames.aether.nodes.preprocess.directive;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.source.Span;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies shared truth values and diagnosed invalid condition values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConditionTest {

    @Test
    @DisplayName("boolean conversion returns shared true and false instances")
    void booleanConversionReturnsSharedInstances() {
        final Condition trueFirst = Condition.of(true);
        final Condition trueSecond = Condition.of(true);
        final Condition falseFirst = Condition.of(false);
        final Condition falseSecond = Condition.of(false);

        assertAll(
                () -> assertThat(trueFirst).isInstanceOf(Condition.True.class).isSameAs(trueSecond),
                () -> assertThat(falseFirst).isInstanceOf(Condition.False.class).isSameAs(falseSecond),
                () -> assertThat(trueFirst).isNotEqualTo(falseFirst));
    }

    @Test
    @DisplayName("an invalid condition rejects a missing proof")
    void invalidRejectsMissingProof() {
        assertThatNullPointerException()
                .isThrownBy(() -> new Condition.Invalid(null))
                .withMessage("proof");
    }

    @Test
    @DisplayName("invalid conditions use type-based proof equality and deterministic hashing")
    void invalidUsesProofValueSemantics() {
        final Diagnostics firstDiagnostics = Diagnostics.create();
        final Diagnostics secondDiagnostics = Diagnostics.create();
        final ErrorReported firstProof = firstDiagnostics.error(Span.of(0, 1, 2), "first");
        final ErrorReported secondProof = secondDiagnostics.error(Span.of(0, 8, 9), "second");
        firstDiagnostics.finish();
        secondDiagnostics.finish();

        final Condition.Invalid first = new Condition.Invalid(firstProof);
        final Condition.Invalid second = new Condition.Invalid(secondProof);

        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first.hashCode()).isEqualTo(1_163_022_927),
                () -> assertThat(second.hashCode()).isEqualTo(1_163_022_927));
    }
}
