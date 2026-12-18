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

import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies replacement insertion deletion and no-op edit shapes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TextEditTest {

    @Test
    @DisplayName("factories retain exact spans and replacement text")
    void createsEditShapes() {
        final SourceId unit = SourceId.of(2);
        final Span span = Span.of(unit, 3, 5);

        assertAll(
                () -> assertThat(TextEdit.replace(span, "x")).isEqualTo(new TextEdit(span, "x")),
                () -> assertThat(TextEdit.insert(unit, 4, "x")).isEqualTo(new TextEdit(Span.empty(unit, 4), "x")),
                () -> assertThat(TextEdit.delete(span)).isEqualTo(new TextEdit(span, "")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> TextEdit.insert(unit, -1, "x")));
    }

    @Test
    @DisplayName("insertion and deletion predicates exclude replacements and no-ops")
    void classifiesEditShapes() {
        final SourceId unit = SourceId.of(0);

        assertAll(
                () -> assertThat(TextEdit.insert(unit, 0, "x").isInsertion()).isTrue(),
                () -> assertThat(TextEdit.insert(unit, 0, "x").isDeletion()).isFalse(),
                () -> assertThat(TextEdit.delete(Span.of(unit, 0, 1)).isDeletion()).isTrue(),
                () -> assertThat(TextEdit.replace(Span.of(unit, 0, 1), "x").isInsertion()).isFalse(),
                () -> assertThat(TextEdit.replace(Span.of(unit, 0, 1), "x").isDeletion()).isFalse(),
                () -> assertThat(new TextEdit(Span.empty(unit, 0), "").isInsertion()).isFalse(),
                () -> assertThat(new TextEdit(Span.empty(unit, 0), "").isDeletion()).isFalse());
    }

    @Test
    @DisplayName("text edits reject null components")
    void rejectsNulls() {
        final Span span = Span.of(0, 0, 1);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> new TextEdit(null, ""))
                        .withMessage("span"),
                () -> assertThatNullPointerException().isThrownBy(() -> new TextEdit(span, null))
                        .withMessage("replacement"),
                () -> assertThatNullPointerException().isThrownBy(() -> TextEdit.insert(null, 0, "x"))
                        .withMessage("unit"));
    }
}
