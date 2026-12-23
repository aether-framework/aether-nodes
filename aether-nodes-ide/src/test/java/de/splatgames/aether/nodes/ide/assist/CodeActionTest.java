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

package de.splatgames.aether.nodes.ide.assist;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.WorkspaceEdit;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies construction, copies and the redacted summary of a code action.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class CodeActionTest {

    /**
     * Edit of one character.
     */
    @NotNull
    private static final WorkspaceEdit EDIT = WorkspaceEdit.of(
            new FileId(0), List.of(new TextReplacement(TextRange.of(0, 1), "hunter2")));

    /**
     * Diagnostic that an action repairs.
     */
    @NotNull
    private static final FileDiagnostic DIAGNOSTIC = new FileDiagnostic(new FileId(0), TextRange.of(0, 1),
            Diagnostic.builder(Severity.WARNING, Message.text("w")).build(), List.of());

    @Test
    @DisplayName("an action has exactly one of edit and data")
    void hasEditOrData() {
        final CodeAction eager = CodeAction.of("Sort keys", CodeActionKind.SOURCE, EDIT);
        final CodeAction lazy = CodeAction.lazy("Rename", CodeActionKind.REFACTOR, "");

        assertThat(eager.title()).isEqualTo("Sort keys");
        assertThat(eager.kind()).isEqualTo(CodeActionKind.SOURCE);
        assertThat(eager.edit()).isSameAs(EDIT);
        assertThat(eager.data()).isNull();
        assertThat(eager.isPreferred()).isFalse();
        assertThat(eager.solved()).isEmpty();
        assertThat(lazy.edit()).isNull();
        assertThat(lazy.data()).isEmpty();
    }

    @Test
    @DisplayName("copies keep every other part")
    void copies() {
        final CodeAction action = CodeAction.lazy("Rename", CodeActionKind.REFACTOR, "key")
                .withSolved(List.of(DIAGNOSTIC)).withPreferred(true);

        assertThat(action.title()).isEqualTo("Rename");
        assertThat(action.data()).isEqualTo("key");
        assertThat(action.isPreferred()).isTrue();
        assertThat(action.solved()).containsExactly(DIAGNOSTIC);
        assertThat(action.withPreferred(false).solved()).containsExactly(DIAGNOSTIC);
        assertThat(action).isEqualTo(CodeAction.lazy("Rename", CodeActionKind.REFACTOR, "key")
                .withPreferred(true).withSolved(List.of(DIAGNOSTIC)));
        assertThat(action).isNotEqualTo(action.withPreferred(false)).isNotEqualTo(action.withSolved(List.of()));
        assertThat(CodeAction.lazy("a", CodeActionKind.SOURCE, "1").hashCode())
                .isNotEqualTo(CodeAction.lazy("a", CodeActionKind.SOURCE, "2").hashCode());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "  ", "a\nb", "a\rb", "a\u2028b", "a\u0085b", "a\tb", "a\u0000"})
    @DisplayName("rejects a blank title and one with a line break, without repeating it")
    void rejectsTitles(@NotNull final String title) {
        assertThatIllegalArgumentException().isThrownBy(() -> CodeAction.of(title, CodeActionKind.SOURCE, EDIT))
                .withMessageStartingWith("the title of a code action is");
        assertThatIllegalArgumentException().isThrownBy(() -> CodeAction.lazy(title, CodeActionKind.SOURCE, "x"));
    }

    @Test
    @DisplayName("rejects an empty edit and data one unit over the limit")
    void rejectsUselessActions() {
        assertThatIllegalArgumentException().isThrownBy(() -> CodeAction.of(
                        "a", CodeActionKind.SOURCE, WorkspaceEdit.builder().build()))
                .withMessage("a code action changes something, but its edit is empty");
        assertThat(CodeAction.lazy("a", CodeActionKind.SOURCE, "x".repeat(4_096)).data()).hasSize(4_096);
        assertThatIllegalArgumentException().isThrownBy(() -> CodeAction.lazy(
                        "a", CodeActionKind.SOURCE, "x".repeat(4_097)))
                .withMessage("the data of a code action has 4097 units, more than 4096");
    }

    @Test
    @DisplayName("the summary shows neither title nor data nor new text")
    void hidesTexts() {
        assertThat(CodeAction.of("password hunter2", CodeActionKind.QUICK_FIX, EDIT).withPreferred(true))
                .hasToString("CodeAction[quickfix, preferred, WorkspaceEdit[1 files, 1 edits], solves 0]");
        assertThat(CodeAction.lazy("password hunter2", CodeActionKind.QUICK_FIX, "hunter2")
                .withSolved(List.of(DIAGNOSTIC)))
                .hasToString("CodeAction[quickfix, lazy, solves 1]");
    }

    @Test
    @DisplayName("rejects null arguments")
    void rejectsNulls() {
        final CodeAction action = CodeAction.lazy("a", CodeActionKind.SOURCE, "x");

        assertThatNullPointerException().isThrownBy(() -> CodeAction.of(null, CodeActionKind.SOURCE, EDIT))
                .withMessage("title");
        assertThatNullPointerException().isThrownBy(() -> CodeAction.of("a", null, EDIT)).withMessage("kind");
        assertThatNullPointerException().isThrownBy(() -> CodeAction.of("a", CodeActionKind.SOURCE, null))
                .withMessage("edit");
        assertThatNullPointerException().isThrownBy(() -> CodeAction.lazy(null, CodeActionKind.SOURCE, "x"))
                .withMessage("title");
        assertThatNullPointerException().isThrownBy(() -> CodeAction.lazy("a", null, "x")).withMessage("kind");
        assertThatNullPointerException().isThrownBy(() -> CodeAction.lazy("a", CodeActionKind.SOURCE, null))
                .withMessage("data");
        assertThatNullPointerException().isThrownBy(() -> action.withSolved(null)).withMessage("diagnostics");
        assertThatNullPointerException().isThrownBy(() -> action.withSolved(Arrays.asList((FileDiagnostic) null)));
    }
}
