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

package de.splatgames.aether.nodes.ide.format;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies immutable formatting preferences and their complete state space.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FormattingOptionsTest {

    @Test
    @DisplayName("defaults to four spaces with all trimming requests disabled")
    void suppliesDefaults() {
        final FormattingOptions options = FormattingOptions.defaults();

        assertThat(options.tabSize()).isEqualTo(4);
        assertThat(options.insertSpaces()).isTrue();
        assertThat(options.trimTrailingWhitespace()).isFalse();
        assertThat(options.insertFinalNewline()).isFalse();
        assertThat(options.trimFinalNewlines()).isFalse();
        assertThat(options.indentUnit()).isEqualTo("    ");
        assertThat(options.hashCode()).isEqualTo(3_723_875);
        assertThat(options.toString()).isEqualTo(
                "FormattingOptions[tabSize=4, insertSpaces=true, trimTrailingWhitespace=false, "
                        + "insertFinalNewline=false, trimFinalNewlines=false]");
        assertThat(FormattingOptions.defaults()).isSameAs(options);
    }

    @Test
    @DisplayName("creates indentation options with trimming disabled")
    void createsIndentationOptions() {
        final FormattingOptions tabs = FormattingOptions.of(8, false);

        assertThat(tabs.tabSize()).isEqualTo(8);
        assertThat(tabs.insertSpaces()).isFalse();
        assertThat(tabs.indentUnit()).isEqualTo("\t");
        assertThat(tabs.trimTrailingWhitespace()).isFalse();
        assertThat(tabs.insertFinalNewline()).isFalse();
        assertThat(tabs.trimFinalNewlines()).isFalse();
    }

    @Test
    @DisplayName("with methods return distinct copies changing only one option")
    void copiesOneOptionAtATime() {
        final FormattingOptions defaults = FormattingOptions.defaults();

        assertThat(defaults.withTabSize(2)).isEqualTo(FormattingOptions.of(2, true)).isNotSameAs(defaults);
        assertThat(defaults.withInsertSpaces(false)).isEqualTo(FormattingOptions.of(4, false)).isNotSameAs(defaults);
        assertThat(defaults.withTrimTrailingWhitespace(true).trimTrailingWhitespace()).isTrue();
        assertThat(defaults.withInsertFinalNewline(true).insertFinalNewline()).isTrue();
        assertThat(defaults.withTrimFinalNewlines(true).trimFinalNewlines()).isTrue();
        assertThat(defaults.withTabSize(4)).isEqualTo(defaults).isNotSameAs(defaults);
    }

    @Test
    @DisplayName("rejects tab sizes outside one through sixty-four")
    void rejectsInvalidTabSizes() {
        assertThatIllegalArgumentException().isThrownBy(() -> FormattingOptions.of(0, true))
                .withMessage("tab size 0 is outside 1..64");
        assertThatIllegalArgumentException().isThrownBy(() -> FormattingOptions.defaults().withTabSize(65))
                .withMessage("tab size 65 is outside 1..64");
    }

    @Test
    @DisplayName("hashes all representable option combinations apart")
    void hashesCompleteStateSpaceApart() {
        final Set<Integer> hashes = new HashSet<>();
        for (int tabSize = 1; tabSize <= FormattingOptions.MAX_TAB_SIZE; tabSize++) {
            for (int flags = 0; flags < 16; flags++) {
                final FormattingOptions options = FormattingOptions.of(tabSize, (flags & 1) != 0)
                        .withTrimTrailingWhitespace((flags & 2) != 0)
                        .withInsertFinalNewline((flags & 4) != 0)
                        .withTrimFinalNewlines((flags & 8) != 0);
                hashes.add(options.hashCode());
            }
        }

        assertThat(hashes).hasSize(1_024);
    }
}
