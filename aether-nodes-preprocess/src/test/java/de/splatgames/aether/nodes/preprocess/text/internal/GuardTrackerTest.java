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

package de.splatgames.aether.nodes.preprocess.text.internal;

import de.splatgames.aether.nodes.preprocess.directive.DirectiveLine;
import de.splatgames.aether.nodes.preprocess.directive.internal.ConditionalDirective;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies whole-unit textual include-guard recognition and invalidation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GuardTrackerTest {

    @Test
    @DisplayName("recognizes one exact ifndef group as an active and completed guard")
    void recognizesGuard() {
        final SourceUnit unit = unit("@ifndef G\n@endif\n");
        final GuardTracker tracker = new GuardTracker(true, "ifndef");

        tracker.conditional(ConditionalDirective.IFNDEF, line(unit, 0, 9, 1, 7), 0, 1);
        final String active = tracker.guardCandidate();
        tracker.conditional(ConditionalDirective.ENDIF, line(unit, 10, 16, 11, 16), 1, 0);

        assertAll(
                () -> assertThat(active).isEqualTo("G"),
                () -> assertThat(tracker.guardCandidate()).isEqualTo("G"),
                () -> assertThat(tracker.finish()).isEqualTo("G"));
    }

    @Test
    @DisplayName("text before or after the group invalidates guard detection")
    void rejectsSurroundingText() {
        final SourceUnit unit = unit("@ifndef G\n@endif\n");
        final GuardTracker before = new GuardTracker(true, "ifndef");
        before.significant();
        before.conditional(ConditionalDirective.IFNDEF, line(unit, 0, 9, 1, 7), 0, 1);
        final GuardTracker after = new GuardTracker(true, "ifndef");
        after.conditional(ConditionalDirective.IFNDEF, line(unit, 0, 9, 1, 7), 0, 1);
        after.conditional(ConditionalDirective.ENDIF, line(unit, 10, 16, 11, 16), 1, 0);
        after.significant();

        assertAll(
                () -> assertThat(before.finish()).isNull(),
                () -> assertThat(after.finish()).isNull());
    }

    @Test
    @DisplayName("an alternative branch at the guard depth invalidates the candidate")
    void rejectsAlternativeBranch() {
        final SourceUnit unit = unit("@ifndef G\n@else\n@endif\n");
        final GuardTracker tracker = new GuardTracker(true, "ifndef");
        tracker.conditional(ConditionalDirective.IFNDEF, line(unit, 0, 9, 1, 7), 0, 1);
        tracker.conditional(ConditionalDirective.ELSE, line(unit, 10, 15, 11, 15), 1, 1);
        tracker.conditional(ConditionalDirective.ENDIF, line(unit, 16, 22, 17, 22), 1, 0);

        assertThat(tracker.finish()).isNull();
    }

    @Test
    @DisplayName("an ifndef opener with extra text is not a guard")
    void rejectsExtraGuardText() {
        final SourceUnit unit = unit("@ifndef G X\n");
        final GuardTracker tracker = new GuardTracker(true, "ifndef");

        tracker.conditional(ConditionalDirective.IFNDEF, line(unit, 0, 11, 1, 7), 0, 1);

        assertThat(tracker.guardCandidate()).isNull();
    }

    @Test
    @DisplayName("caller-classified token guards accept ifndef and if opener candidates")
    void acceptsCallerClassifiedCandidates() {
        final SourceUnit unit = unit("@if guard\n@endif\n");
        final GuardTracker ifndef = new GuardTracker(true);
        ifndef.conditional(
                ConditionalDirective.IFNDEF, line(unit, 0, 9, 1, 3), 0, 1, "G");
        ifndef.conditional(
                ConditionalDirective.ENDIF, line(unit, 10, 16, 11, 16), 1, 0, null);
        final GuardTracker condition = new GuardTracker(true);
        condition.conditional(
                ConditionalDirective.IF, line(unit, 0, 9, 1, 3), 0, 1, "H");
        condition.conditional(
                ConditionalDirective.ENDIF, line(unit, 10, 16, 11, 16), 1, 0, null);

        assertAll(
                () -> assertThat(ifndef.finish()).isEqualTo("G"),
                () -> assertThat(condition.finish()).isEqualTo("H"));
    }

    @Test
    @DisplayName("a missing caller-classified opener candidate invalidates detection")
    void rejectsMissingCallerCandidate() {
        final SourceUnit unit = unit("@if guard\n");
        final GuardTracker tracker = new GuardTracker(true);

        tracker.conditional(ConditionalDirective.IF, line(unit, 0, 9, 1, 3), 0, 1, null);

        assertThat(tracker.guardCandidate()).isNull();
    }

    @Test
    @DisplayName("disabled detection never produces a candidate")
    void remainsDisabledWithoutIfndef() {
        final SourceUnit unit = unit("@ifndef G\n");
        final GuardTracker tracker = new GuardTracker(true, null);

        tracker.conditional(ConditionalDirective.IFNDEF, line(unit, 0, 9, 1, 7), 0, 1);

        assertThat(tracker.guardCandidate()).isNull();
    }

    /**
     * Creates one source unit for a tracker fixture.
     *
     * @param text the exact source text
     * @return the root unit
     */
    @NotNull
    private static SourceUnit unit(@NotNull final String text) {
        return SourceMap.create().addRoot(SourceText.of("guard.cfg", text));
    }

    /**
     * Creates one directive line from literal fixture offsets.
     *
     * @param unit the fixture unit
     * @param start the line start
     * @param end the content end
     * @param nameStart the directive-name start
     * @param nameEnd the directive-name end
     * @return the parsed directive line
     */
    @NotNull
    private static DirectiveLine line(@NotNull final SourceUnit unit,
            final int start,
            final int end,
            final int nameStart,
            final int nameEnd) {
        return DirectiveLine.of(unit, unit.span(start, end), unit.span(nameStart, nameEnd));
    }
}
