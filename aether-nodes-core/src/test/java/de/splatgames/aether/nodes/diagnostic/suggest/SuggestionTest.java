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

package de.splatgames.aether.nodes.diagnostic.suggest;

import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies suggestion sorting, overlap validation, copies and structural identity.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SuggestionTest {

    @Test
    @DisplayName("edits sort stably by unit start and end")
    void sortsEditsDeterministically() {
        final TextEdit laterUnit = TextEdit.replace(Span.of(2, 0, 1), "c");
        final TextEdit replacement = TextEdit.replace(Span.of(1, 5, 8), "b");
        final TextEdit insertion = TextEdit.insert(SourceId.of(1), 5, "a");
        final Suggestion suggestion = Suggestion.of(Message.text("fix"), Applicability.MACHINE_APPLICABLE,
                List.of(laterUnit, replacement, insertion));

        assertAll(
                () -> assertThat(suggestion.edits()).containsExactly(insertion, replacement, laterUnit),
                () -> assertThat(suggestion.style()).isEqualTo(SuggestionStyle.AUTO),
                () -> assertThat(suggestion.applicability()).isEqualTo(Applicability.MACHINE_APPLICABLE),
                () -> assertThatThrownBy(() -> suggestion.edits().clear())
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("overlaps and duplicate insertion offsets are rejected within one unit")
    void rejectsConflictingEdits() {
        final TextEdit left = TextEdit.replace(Span.of(0, 5, 8), "a");
        final TextEdit overlap = TextEdit.replace(Span.of(0, 7, 9), "b");
        final TextEdit insertion = TextEdit.insert(SourceId.of(0), 5, "a");
        final TextEdit insertionAgain = TextEdit.insert(SourceId.of(0), 5, "b");

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Suggestion.of(
                        Message.text("fix"), Applicability.UNSPECIFIED, List.of(left, overlap))),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Suggestion.of(
                        Message.text("fix"), Applicability.UNSPECIFIED, List.of(insertion, insertionAgain))),
                () -> assertThat(Suggestion.of(Message.text("fix"), Applicability.UNSPECIFIED,
                        List.of(insertion, left)).edits()).containsExactly(insertion, left),
                () -> assertThat(Suggestion.of(Message.text("fix"), Applicability.UNSPECIFIED,
                        List.of(left, TextEdit.replace(Span.of(1, 7, 9), "b"))).edits()).hasSize(2));
    }

    @Test
    @DisplayName("empty lists no-op edits and null elements are rejected")
    void rejectsInvalidLists() {
        final TextEdit noOp = new TextEdit(Span.empty(SourceId.of(0), 0), "");
        final List<TextEdit> withNull = new ArrayList<>();
        withNull.add(null);

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Suggestion.of(
                        Message.text("fix"), Applicability.UNSPECIFIED, List.of())),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Suggestion.of(
                        Message.text("fix"), Applicability.UNSPECIFIED, List.of(noOp))),
                () -> assertThatNullPointerException().isThrownBy(() -> Suggestion.of(
                        Message.text("fix"), Applicability.UNSPECIFIED, withNull)).withMessage("edits[0]"),
                () -> assertThatNullPointerException().isThrownBy(() -> Suggestion.of(
                        null, Applicability.UNSPECIFIED, List.of(noOp))).withMessage("message"));
    }

    @Test
    @DisplayName("with copies replace one policy value and preserve structural equality")
    void createsPolicyCopies() {
        final Suggestion original = Suggestion.replace(Span.of(0, 1, 2), "x", "replace");
        final Suggestion applicable = original.withApplicability(Applicability.MACHINE_APPLICABLE);
        final Suggestion diff = applicable.withStyle(SuggestionStyle.DIFF);
        final Suggestion equal = Suggestion.of(Message.text("replace"), Applicability.MAYBE_INCORRECT,
                List.of(TextEdit.replace(Span.of(0, 1, 2), "x")));

        assertAll(
                () -> assertThat(original.applicability()).isEqualTo(Applicability.MAYBE_INCORRECT),
                () -> assertThat(applicable.style()).isEqualTo(SuggestionStyle.AUTO),
                () -> assertThat(diff.style()).isEqualTo(SuggestionStyle.DIFF),
                () -> assertThat(original).isEqualTo(equal).hasSameHashCodeAs(equal),
                () -> assertThat(original.toString())
                        .isEqualTo("suggestion[MAYBE_INCORRECT] \"replace\" (1 edits)"),
                () -> assertThat(Suggestion.replace(Span.of(0, 0, 1), "x", "x".repeat(1_000)).toString())
                        .hasSize(128).endsWith("..."));
    }
}
