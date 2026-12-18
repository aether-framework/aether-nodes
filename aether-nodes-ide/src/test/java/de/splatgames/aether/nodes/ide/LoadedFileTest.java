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

package de.splatgames.aether.nodes.ide;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.TraceFrame;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies loaded text and locationless load diagnostics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LoadedFileTest {

    @Test
    @DisplayName("copies the locationless diagnostic list")
    void copiesDiagnostics() {
        final Diagnostic diagnostic = locationless();
        final List<Diagnostic> input = new ArrayList<>(List.of(diagnostic));
        final LoadedFile loaded = new LoadedFile(SourceText.of("disk", "x"), input);
        input.clear();

        assertThat(loaded.loadDiagnostics()).containsExactly(diagnostic);
        assertThatThrownBy(() -> loaded.loadDiagnostics().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThat(loaded).isEqualTo(new LoadedFile(SourceText.of("disk", "x"), List.of(diagnostic)));
        assertThat(loaded.toString()).isEqualTo("LoadedFile[length=1, bomLength=0, diagnostics=1]");
    }

    @Test
    @DisplayName("rejects null components and elements")
    void rejectsNulls() {
        assertThatNullPointerException().isThrownBy(() -> new LoadedFile(null, List.of())).withMessage("text");
        assertThatNullPointerException().isThrownBy(() -> new LoadedFile(SourceText.of("x", ""), null))
                .withMessage("loadDiagnostics");
        final List<Diagnostic> diagnostics = new ArrayList<>();
        diagnostics.add(null);
        assertThatNullPointerException().isThrownBy(() -> new LoadedFile(SourceText.of("x", ""), diagnostics));
        assertThat(FileLoader.none()).isSameAs(FileLoader.none());
        assertThatNullPointerException().isThrownBy(() -> FileLoader.none().load(null, Cancellation.NONE))
                .withMessage("path");
        assertThatNullPointerException().isThrownBy(() -> FileLoader.none().load(VfsPath.of("mem:///x"), null))
                .withMessage("cancellation");
    }

    @Test
    @DisplayName("rejects every source-bearing diagnostic shape")
    void rejectsLocatedDiagnostics() {
        final Span span = SourceUnit.standalone(SourceText.of("other", "x")).span(0, 1);
        final Diagnostic label = Diagnostic.builder(Severity.WARNING, Message.text("load"))
                .label(Label.primary(span)).build();
        final Diagnostic note = locationless().withNote(Note.note("child").withLabel(Label.secondary(span, "site")));
        final Diagnostic suggestion = Diagnostic.builder(Severity.WARNING, Message.text("load"))
                .suggest(Suggestion.replace(span, "y", "replace")).build();
        final Diagnostic trace = Diagnostic.builder(Severity.WARNING, Message.text("load"))
                .trace(new TraceFrame(Message.text("frame"), span)).build();

        assertLocatedRejected(label, 0);
        assertLocatedRejected(note, 0);
        assertLocatedRejected(suggestion, 0);
        assertLocatedRejected(trace, 0);
    }

    /**
     * Creates one locationless warning.
     *
     * @return a stable locationless diagnostic
     */
    @NotNull
    private static Diagnostic locationless() {
        return Diagnostic.builder(Severity.WARNING, Message.text("load")).build();
    }

    /**
     * Requires one located diagnostic to be rejected at its list index.
     *
     * @param diagnostic the source-bearing diagnostic
     * @param index the expected list index
     */
    private static void assertLocatedRejected(@NotNull final Diagnostic diagnostic, final int index) {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new LoadedFile(SourceText.of("disk", "x"), List.of(diagnostic)))
                .withMessage("load diagnostic " + index
                        + " has a source location; load diagnostics must be locationless");
    }
}
