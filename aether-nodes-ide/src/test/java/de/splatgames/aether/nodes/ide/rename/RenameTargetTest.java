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

import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies construction, copies and the redacted summary of a rename target.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class RenameTargetTest {

    @Test
    @DisplayName("a target has no placeholder until one is set, and the copy keeps the range")
    void setsPlaceholder() {
        final RenameTarget target = RenameTarget.of(TextRange.of(4, 14));

        assertThat(target.range()).isEqualTo(TextRange.of(4, 14));
        assertThat(target.withPlaceholder("max size").placeholder()).isEqualTo("max size");
        assertThat(target.withPlaceholder("max size").range()).isEqualTo(TextRange.of(4, 14));
        assertThat(target.placeholder()).isNull();
    }

    @Test
    @DisplayName("an empty range is rejected with its offset")
    void rejectsEmptyRange() {
        assertThatIllegalArgumentException().isThrownBy(() -> RenameTarget.of(TextRange.of(7, 7)))
                .withMessage("the range of a rename target is not empty, but it is at 7");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "\u00A0"})
    @DisplayName("a blank or empty placeholder is kept, because a quoted name can be like that")
    void acceptsBlankPlaceholders(@NotNull final String placeholder) {
        assertThat(RenameTarget.of(TextRange.of(0, 3)).withPlaceholder(placeholder).placeholder())
                .isEqualTo(placeholder);
    }

    @ParameterizedTest
    @ValueSource(strings = {"\n", "a\nb", "a\rb", "a\u2029b", "a\u0000"})
    @DisplayName("a placeholder with a line break or a control character is rejected without repeating it")
    void rejectsPlaceholders(@NotNull final String placeholder) {
        final RenameTarget target = RenameTarget.of(TextRange.of(0, 1));
        assertThatIllegalArgumentException().isThrownBy(() -> target.withPlaceholder(placeholder))
                .withMessageStartingWith("the placeholder of a rename target is");
    }

    @Test
    @DisplayName("range and placeholder decide about equality, and targets of one name hash apart")
    void comparesValues() {
        final RenameTarget target = RenameTarget.of(TextRange.of(0, 1)).withPlaceholder("a");

        assertThat(target).isEqualTo(RenameTarget.of(TextRange.of(0, 1)).withPlaceholder("a"))
                .hasSameHashCodeAs(RenameTarget.of(TextRange.of(0, 1)).withPlaceholder("a"))
                .isNotEqualTo(RenameTarget.of(TextRange.of(0, 1)))
                .isNotEqualTo(target.withPlaceholder("b"))
                .isNotEqualTo(RenameTarget.of(TextRange.of(0, 2)).withPlaceholder("a"))
                .isNotEqualTo("a");
        final Set<Integer> hashes = new HashSet<>();
        for (int offset = 0; offset < 100; offset++) {
            hashes.add(RenameTarget.of(TextRange.of(offset, offset + 1)).withPlaceholder("a").hashCode());
        }
        assertThat(hashes).hasSize(100);
    }

    @Test
    @DisplayName("the summary shows the range and never the name")
    void hidesName() {
        assertThat(RenameTarget.of(TextRange.of(4, 14)).withPlaceholder("hunter2"))
                .hasToString("RenameTarget[4, 14)");
    }

    @Test
    @DisplayName("null arguments are rejected by name")
    void rejectsNull() {
        assertThatNullPointerException().isThrownBy(() -> RenameTarget.of(null)).withMessage("range");
        assertThatNullPointerException().isThrownBy(() -> RenameTarget.of(TextRange.of(0, 1)).withPlaceholder(null))
                .withMessage("text");
    }
}
