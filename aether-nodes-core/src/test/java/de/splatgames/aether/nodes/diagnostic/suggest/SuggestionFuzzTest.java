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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.source.Span;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

/**
 * Fuzzes edit sorting, overlap rejection and deterministic application.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SuggestionFuzzTest {

    /**
     * Synthetic source length used by every generated edit.
     */
    private static final int SOURCE_LENGTH = 128;

    @FuzzTest
    @DisplayName("arbitrary edit lists either reject or sort into one unambiguous source rewrite")
    void editListsSortOrReject(@NotNull final FuzzedDataProvider data) {
        final int count = data.consumeInt(0, 32);
        final List<TextEdit> edits = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            final int first = data.consumeInt(0, SOURCE_LENGTH);
            final int second = data.consumeInt(0, SOURCE_LENGTH);
            final int start = Math.min(first, second);
            final int end = Math.max(first, second);
            edits.add(TextEdit.replace(Span.of(0, start, end), data.consumeString(8)));
        }
        final Suggestion suggestion;
        try {
            suggestion = Suggestion.of(Message.text("fix"), Applicability.UNSPECIFIED, edits);
        } catch (final IllegalArgumentException ignored) {
            return;
        }
        final List<TextEdit> sorted = suggestion.edits();
        for (int index = 1; index < sorted.size(); index++) {
            final TextEdit previous = sorted.get(index - 1);
            final TextEdit current = sorted.get(index);
            if (previous.span().start() > current.span().start()
                    || previous.span().end() > current.span().start()
                    || (previous.span().isEmpty() && current.span().isEmpty()
                    && previous.span().start() == current.span().start())) {
                throw new AssertionError("accepted suggestion is not sorted and non-overlapping");
            }
        }
        final String source = "x".repeat(SOURCE_LENGTH);
        final StringBuilder backwards = new StringBuilder(source);
        for (int index = sorted.size() - 1; index >= 0; index--) {
            final TextEdit edit = sorted.get(index);
            backwards.replace(edit.span().start(), edit.span().end(), edit.replacement());
        }
        final StringBuilder forwards = new StringBuilder(source);
        int shift = 0;
        for (final TextEdit edit : sorted) {
            forwards.replace(edit.span().start() + shift, edit.span().end() + shift, edit.replacement());
            shift += edit.replacement().length() - edit.span().length();
        }
        if (!backwards.toString().equals(forwards.toString())) {
            throw new AssertionError("accepted edit order produced ambiguous application results");
        }
    }
}
