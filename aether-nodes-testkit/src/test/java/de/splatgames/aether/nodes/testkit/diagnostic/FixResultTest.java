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

import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies immutable fix-result value behavior.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FixResultTest {

    @Test
    @DisplayName("copies and freezes all collections")
    void copiesAndFreezesCollections() {
        final SourceId unit = SourceId.of(0);
        final Suggestion suggestion = suggestion(unit, 0, 1, "x");
        final Map<SourceId, String> texts = new HashMap<>();
        final List<Suggestion> applied = new ArrayList<>();
        texts.put(unit, "x");
        applied.add(suggestion);
        final FixResult result = new FixResult(texts, applied, List.of());
        texts.clear();
        applied.clear();

        assertThat(result.texts()).containsEntry(unit, "x");
        assertThat(result.applied()).containsExactly(suggestion);
        assertThatThrownBy(() -> result.texts().put(unit, "y"))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> result.applied().add(suggestion))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("defines emptiness and a bounded summary from applied candidates")
    void definesEmptinessAndSummary() {
        final SourceId unit = SourceId.of(0);
        final Suggestion first = suggestion(unit, 0, 1, "x");
        final Suggestion second = suggestion(unit, 1, 2, "y");
        final FixResult empty = new FixResult(Map.of(), List.of(), List.of());
        final FixResult populated = new FixResult(
                Map.of(unit, "xy"), List.of(first, second), List.of(first));

        assertThat(empty.isEmpty()).isTrue();
        assertThat(populated.isEmpty()).isFalse();
        assertThat(populated).hasToString("FixResult[units=1, applied=2, skipped=1]");
    }

    @Test
    @DisplayName("rejects null collections and contents")
    @SuppressWarnings("DataFlowIssue")
    void rejectsNulls() {
        assertThatNullPointerException().isThrownBy(() -> new FixResult(null, List.of(), List.of()));
        final Map<SourceId, String> texts = new HashMap<>();
        texts.put(SourceId.of(0), null);
        assertThatNullPointerException().isThrownBy(() -> new FixResult(texts, List.of(), List.of()));
    }

    @NotNull
    private static Suggestion suggestion(@NotNull final SourceId unit, final int start, final int end,
                                         @NotNull final String replacement) {
        return Suggestion.of(Message.text("fix"), Applicability.MACHINE_APPLICABLE,
                List.of(new TextEdit(Span.of(unit, start, end), replacement)));
    }
}
