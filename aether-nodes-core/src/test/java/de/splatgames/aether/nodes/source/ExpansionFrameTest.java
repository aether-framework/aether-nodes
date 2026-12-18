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
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies expansion-frame value semantics and required components.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExpansionFrameTest {

    @Test
    @DisplayName("components and structural equality retain an optional definition site")
    void retainsComponentsAndEquality() {
        final ExpansionFrame frame = new ExpansionFrame(
                SourceId.of(3), "F", ExpansionKind.FUNCTION_MACRO,
                Span.of(1, 4, 8), Span.of(0, 10, 20));
        final ExpansionFrame equal = new ExpansionFrame(
                SourceId.of(3), "F", ExpansionKind.FUNCTION_MACRO,
                Span.of(1, 4, 8), Span.of(0, 10, 20));
        final ExpansionFrame withoutDefinition = new ExpansionFrame(
                SourceId.of(3), "F", ExpansionKind.FUNCTION_MACRO,
                Span.of(1, 4, 8), null);

        assertAll(
                () -> assertThat(frame).isEqualTo(equal),
                () -> assertThat(frame.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(frame.definitionSite()).isEqualTo(Span.of(0, 10, 20)),
                () -> assertThat(withoutDefinition.definitionSite()).isNull());
    }

    @Test
    @DisplayName("required components reject null with their component names")
    void rejectsNullRequiredComponents() {
        final SourceId unit = SourceId.of(0);
        final Span callSite = Span.empty(unit, 0);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ExpansionFrame(null, "F", ExpansionKind.OTHER, callSite, null))
                        .withMessage("unit"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ExpansionFrame(unit, null, ExpansionKind.OTHER, callSite, null))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ExpansionFrame(unit, "F", null, callSite, null))
                        .withMessage("kind"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ExpansionFrame(unit, "F", ExpansionKind.OTHER, null, null))
                        .withMessage("callSite"));
    }
}
