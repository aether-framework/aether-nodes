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

package de.splatgames.aether.nodes.testkit.diagnostic;

import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies normalized location rule boundaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LocationRuleTest {

    @Test
    @DisplayName("any location accepts located, invalid and absent placements")
    void anyLocationAcceptsEveryPlacement() {
        final LocationRule rule = new LocationRule.AnyLocation();

        assertThat(rule.matches(located(1, 2))).isTrue();
        assertThat(rule.matches(ActualDiagnostic.Location.invalid(Span.of(0, 0, 9), "/main"))).isTrue();
        assertThat(rule.matches(ActualDiagnostic.Location.none())).isTrue();
    }

    @Test
    @DisplayName("line and coordinate rules require an allowed located unit")
    void lineRulesRequireAllowedUnit() {
        final LocationRule onLine = new LocationRule.OnLine(List.of(SourceId.of(0)), 1);
        final LocationRule exact = new LocationRule.AtLine(List.of(SourceId.of(0)), 1, 1, 1, 3);

        assertThat(onLine.matches(located(0, 2))).isTrue();
        assertThat(exact.matches(located(0, 2))).isTrue();
        assertThat(exact.matches(new ActualDiagnostic.Location(
                Span.of(1, 0, 2), "/other", ActualDiagnostic.Placement.LOCATED,
                1, 1, 1, 3))).isFalse();
    }

    @Test
    @DisplayName("single-caret offset rules alone accept an empty alternative")
    void singleCaretOffsetRuleAcceptsEmptyAlternative() {
        final LocationRule loose = new LocationRule.AtOffsets(List.of(SourceId.of(0)), 1, 2, true);
        final LocationRule exact = new LocationRule.AtOffsets(List.of(SourceId.of(0)), 1, 2, false);
        final ActualDiagnostic.Location empty = new ActualDiagnostic.Location(
                Span.empty(SourceId.of(0), 1), "/main", ActualDiagnostic.Placement.LOCATED,
                1, 2, 1, 2);

        assertThat(loose.matches(empty)).isTrue();
        assertThat(exact.matches(empty)).isFalse();
    }

    @NotNull
    private static ActualDiagnostic.Location located(final int start, final int end) {
        return new ActualDiagnostic.Location(Span.of(0, start, end), "/main",
                ActualDiagnostic.Placement.LOCATED, 1, start + 1, 1, end + 1);
    }
}
