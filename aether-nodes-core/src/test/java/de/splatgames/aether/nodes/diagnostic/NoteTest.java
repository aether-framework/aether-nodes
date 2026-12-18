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

package de.splatgames.aether.nodes.diagnostic;

import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.source.Span;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies flat note values, labels, copies and bounded summaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NoteTest {

    @Test
    @DisplayName("note and help factories create locationless literal children")
    void createsLiteralChildren() {
        assertAll(
                () -> assertThat(Note.note("context").kind()).isEqualTo(NoteKind.NOTE),
                () -> assertThat(Note.help("try this").kind()).isEqualTo(NoteKind.HELP),
                () -> assertThat(Note.note("context").message()).isEqualTo(Message.text("context")),
                () -> assertThat(Note.note("context").isLocated()).isFalse());
    }

    @Test
    @DisplayName("of copies labels and withLabel appends without changing the source")
    void copiesAndAppendsLabels() {
        final Label first = Label.secondary(Span.of(0, 1, 2), "first");
        final Label second = Label.secondary(Span.of(0, 3, 4), "second");
        final List<Label> mutable = new ArrayList<>(List.of(first));
        final Note original = Note.of(NoteKind.NOTE, Message.text("context"), mutable);
        mutable.clear();
        final Note appended = original.withLabel(second);

        assertAll(
                () -> assertThat(original.labels()).containsExactly(first),
                () -> assertThat(appended.labels()).containsExactly(first, second),
                () -> assertThat(appended.isLocated()).isTrue(),
                () -> assertThat(original).isEqualTo(Note.of(NoteKind.NOTE, Message.text("context"), List.of(first))),
                () -> assertThat(original).hasSameHashCodeAs(
                        Note.of(NoteKind.NOTE, Message.text("context"), List.of(first))),
                () -> assertThatThrownBy(() -> original.labels().add(second))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("note summaries are bounded and use raw message text")
    void boundsToString() {
        final Note shortNote = Note.help("try this");
        final Note longNote = Note.note("x".repeat(1_000));

        assertAll(
                () -> assertThat(shortNote.toString()).isEqualTo("help: \"try this\""),
                () -> assertThat(longNote.toString()).hasSize(128).endsWith("..."));
    }

    @Test
    @DisplayName("note construction rejects null parts and elements")
    void rejectsNulls() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> Note.note(null)).withMessage("text"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Note.of(null, Message.text("x"), List.of())).withMessage("kind"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Note.of(NoteKind.NOTE, null, List.of())).withMessage("message"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Note.of(NoteKind.NOTE, Message.text("x"), null)).withMessage("labels"),
                () -> assertThatNullPointerException().isThrownBy(() -> Note.note("x").withLabel(null))
                        .withMessage("label"));
    }
}
