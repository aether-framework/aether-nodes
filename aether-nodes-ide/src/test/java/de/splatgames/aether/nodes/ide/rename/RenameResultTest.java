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

package de.splatgames.aether.nodes.ide.rename;

import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.WorkspaceEdit;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies the edits of a rename and their notice.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class RenameResultTest {

    /**
     * An edit of one file.
     */
    @NotNull
    private static final WorkspaceEdit EDIT = WorkspaceEdit.of(
            new FileId(0), List.of(new TextReplacement(TextRange.of(0, 1), "x")));

    @Test
    @DisplayName("an answer has no notice until one is added, and adding one leaves the original alone")
    void addsNotice() {
        final RenameResult.Edits plain = RenameResult.of(EDIT);
        final RenameResult.Edits noted = plain.withNotice("look at the code");

        assertThat(plain.notice()).isNull();
        assertThat(noted.notice()).isEqualTo("look at the code");
        assertThat(noted.edit()).isSameAs(EDIT);
        assertThat(noted.withNotice("other").notice()).isEqualTo("other");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "a\nb", "a\rb", "a\u2028b", "a\tb"})
    @DisplayName("a blank notice and one with a line break are rejected without repeating it")
    void rejectsNotices(@NotNull final String notice) {
        assertThatIllegalArgumentException().isThrownBy(() -> RenameResult.of(EDIT).withNotice(notice))
                .withMessageStartingWith("the notice of a rename is");
    }

    @Test
    @DisplayName("edit and notice decide about equality, and the summary keeps the notice to itself")
    void comparesValues() {
        final RenameResult.Edits noted = RenameResult.of(EDIT).withNotice("`hunter2` stays");

        assertThat(noted).isEqualTo(RenameResult.of(EDIT).withNotice("`hunter2` stays"))
                .hasSameHashCodeAs(RenameResult.of(EDIT).withNotice("`hunter2` stays"))
                .hasToString("Edits[1 files, notice=true]")
                .isNotEqualTo(RenameResult.of(EDIT))
                .isNotEqualTo(RenameResult.of(WorkspaceEdit.builder().build()).withNotice("`hunter2` stays"))
                .isNotEqualTo("a");
        assertThatNullPointerException().isThrownBy(() -> RenameResult.of(EDIT).withNotice(null))
                .withMessage("text");
    }
}
