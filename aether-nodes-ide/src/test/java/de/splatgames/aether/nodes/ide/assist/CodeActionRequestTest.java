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

import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies defaults, copies and the filter of a code action request.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class CodeActionRequestTest {

    /**
     * Request that every test changes.
     */
    @NotNull
    private static final CodeActionRequest REQUEST = CodeActionRequest.of(new FileId(2), TextRange.of(3, 5));

    @Test
    @DisplayName("a new request has no filter, was invoked by the user and checks its own file")
    void hasDefaults() {
        assertThat(REQUEST.file()).isEqualTo(new FileId(2));
        assertThat(REQUEST.range()).isEqualTo(TextRange.of(3, 5));
        assertThat(REQUEST.only()).isEmpty();
        assertThat(REQUEST.trigger()).isSameAs(CodeActionRequest.Trigger.INVOKED);
        assertThat(REQUEST.checkedFiles()).containsExactly(new FileId(2));
        assertThat(REQUEST).hasToString(
                "CodeActionRequest[file=2, range=[3, 5), only=0, trigger=INVOKED, checkedFiles=1]");
        assertThat(CodeActionRequest.MAX_ACTIONS).isEqualTo(256);
    }

    @Test
    @DisplayName("copies change one part and keep the others")
    void copies() {
        final List<FileId> files = new ArrayList<>(List.of(new FileId(7), new FileId(2)));
        final CodeActionRequest changed = REQUEST
                .withOnly(List.of(CodeActionKind.SOURCE, CodeActionKind.QUICK_FIX, CodeActionKind.SOURCE))
                .withTrigger(CodeActionRequest.Trigger.AUTOMATIC)
                .withCheckedFiles(files);
        files.clear();

        assertThat(changed.file()).isEqualTo(REQUEST.file());
        assertThat(changed.range()).isEqualTo(REQUEST.range());
        assertThat(changed.only()).containsExactly(CodeActionKind.QUICK_FIX, CodeActionKind.SOURCE);
        assertThat(changed.trigger()).isSameAs(CodeActionRequest.Trigger.AUTOMATIC);
        assertThat(changed.checkedFiles()).containsExactlyInAnyOrder(new FileId(2), new FileId(7));
        assertThat(REQUEST.only()).isEmpty();
        assertThat(changed.withOnly(Set.of()).only()).isEmpty();
        assertThatThrownBy(() -> changed.only().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> changed.checkedFiles().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("without a filter everything is wanted and nothing is asked for")
    void filters() {
        final CodeActionRequest source = REQUEST.withOnly(Set.of(CodeActionKind.SOURCE));

        assertThat(REQUEST.wants(CodeActionKind.SOURCE_FIX_ALL)).isTrue();
        assertThat(REQUEST.asksFor(CodeActionKind.SOURCE_FIX_ALL)).isFalse();
        assertThat(source.wants(CodeActionKind.SOURCE_FIX_ALL)).isTrue();
        assertThat(source.asksFor(CodeActionKind.SOURCE_FIX_ALL)).isTrue();
        assertThat(source.wants(CodeActionKind.QUICK_FIX)).isFalse();
        assertThat(source.asksFor(CodeActionKind.QUICK_FIX)).isFalse();
    }

    @Test
    @DisplayName("rejects null arguments")
    void rejectsNulls() {
        assertThatNullPointerException().isThrownBy(() -> CodeActionRequest.of(null, TextRange.of(0, 0)))
                .withMessage("file");
        assertThatNullPointerException().isThrownBy(() -> CodeActionRequest.of(new FileId(0), null))
                .withMessage("range");
        assertThatNullPointerException().isThrownBy(() -> REQUEST.withOnly(null)).withMessage("kinds");
        assertThatNullPointerException().isThrownBy(() -> REQUEST.withOnly(Arrays.asList((CodeActionKind) null)))
                .withMessage("kinds element");
        assertThatNullPointerException().isThrownBy(() -> REQUEST.withTrigger(null)).withMessage("value");
        assertThatNullPointerException().isThrownBy(() -> REQUEST.withCheckedFiles(null)).withMessage("files");
        assertThatNullPointerException().isThrownBy(() -> REQUEST.withCheckedFiles(Arrays.asList((FileId) null)))
                .withMessage("files element");
        assertThatNullPointerException().isThrownBy(() -> REQUEST.wants(null)).withMessage("kind");
        assertThatNullPointerException().isThrownBy(() -> REQUEST.asksFor(null)).withMessage("kind");
    }
}
