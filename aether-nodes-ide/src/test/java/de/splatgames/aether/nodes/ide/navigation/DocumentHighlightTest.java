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


package de.splatgames.aether.nodes.ide.navigation;

import de.splatgames.aether.nodes.source.text.TextRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies document-highlight values, their factory, equality and hashes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DocumentHighlightTest {

    @Test
    @DisplayName("the text factory creates a textual highlight with a bounded description")
    void createsTextHighlight() {
        final DocumentHighlight highlight = DocumentHighlight.text(TextRange.of(4, 6));

        assertThat(highlight.range()).isEqualTo(TextRange.of(4, 6));
        assertThat(highlight.kind()).isSameAs(DocumentHighlightKind.TEXT);
        assertThat(highlight).hasToString("DocumentHighlight[range=[4, 6), kind=TEXT]");
        assertThat(new DocumentHighlight(TextRange.of(4, 6), DocumentHighlightKind.WRITE))
                .hasToString("DocumentHighlight[range=[4, 6), kind=WRITE]");
    }

    @Test
    @DisplayName("equality uses range and kind")
    void comparesComponents() {
        final DocumentHighlight read = new DocumentHighlight(TextRange.of(1, 2), DocumentHighlightKind.READ);

        assertThat(read).isEqualTo(new DocumentHighlight(TextRange.of(1, 2), DocumentHighlightKind.READ));
        assertThat(read.hashCode())
                .isEqualTo(new DocumentHighlight(TextRange.of(1, 2), DocumentHighlightKind.READ).hashCode());
        assertThat(read).isNotEqualTo(new DocumentHighlight(TextRange.of(1, 2), DocumentHighlightKind.WRITE));
        assertThat(read).isNotEqualTo(new DocumentHighlight(TextRange.of(1, 3), DocumentHighlightKind.READ));
        assertThat(read).isNotEqualTo(null);
    }

    @Test
    @DisplayName("highlights sharing a range or a kind still hash apart")
    void hashesApart() {
        final Set<Integer> hashes = new HashSet<>();
        for (final DocumentHighlightKind kind : DocumentHighlightKind.values()) {
            hashes.add(new DocumentHighlight(TextRange.of(7, 7), kind).hashCode());
        }
        for (int offset = 0; offset < 64; offset++) {
            hashes.add(DocumentHighlight.text(TextRange.of(offset, offset)).hashCode());
            hashes.add(DocumentHighlight.text(TextRange.of(0, offset + 100)).hashCode());
        }

        assertThat(hashes).hasSize(3 + 64 + 64 - 1);
    }

    @Test
    @DisplayName("kinds keep their frozen order of specificity")
    void keepsKindOrder() {
        assertThat(List.of(DocumentHighlightKind.values())).containsExactly(
                DocumentHighlightKind.TEXT, DocumentHighlightKind.READ, DocumentHighlightKind.WRITE);
    }

    @Test
    @DisplayName("rejects null components and factory arguments")
    void rejectsNulls() {
        assertThatNullPointerException()
                .isThrownBy(() -> new DocumentHighlight(null, DocumentHighlightKind.TEXT))
                .withMessage("range");
        assertThatNullPointerException()
                .isThrownBy(() -> new DocumentHighlight(TextRange.of(0, 0), null))
                .withMessage("kind");
        assertThatNullPointerException().isThrownBy(() -> DocumentHighlight.text(null)).withMessage("range");
    }
}
