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

package de.splatgames.aether.nodes.format.internal;

import de.splatgames.aether.nodes.format.PrintOptions;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies constant-time indentation derivation and deferred rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IndentationTest {

    @Test
    @DisplayName("space indentation combines root indents and aligns")
    void spacesCombineAllCounters() throws IOException {
        final PrintOptions options = PrintOptions.defaults();
        final Indentation indentation = Indentation.root(3)
                .indent(options)
                .align(2, options)
                .indent(options);

        assertAll(
                () -> assertThat(indentation.width(4)).isEqualTo(13L),
                () -> assertThat(indentation.length()).isEqualTo(13L),
                () -> assertThat(render(indentation)).isEqualTo("             "));
    }

    @Test
    @DisplayName("tab indentation keeps trailing aligns after the last indent as spaces")
    void tabsKeepTrailingAlignsAsSpaces() throws IOException {
        final PrintOptions options = PrintOptions.defaults().withTabs(true);
        final Indentation indentation = Indentation.root(0)
                .indent(options)
                .indent(options)
                .align(2, options);

        assertAll(
                () -> assertThat(indentation).isEqualTo(new Indentation(0, 2, 2, 1)),
                () -> assertThat(indentation.width(4)).isEqualTo(10L),
                () -> assertThat(indentation.length()).isEqualTo(4L),
                () -> assertThat(render(indentation)).isEqualTo("\t\t  "));
    }

    @Test
    @DisplayName("tab indentation converts pending aligns into tabs at the next indent")
    void tabsConvertPendingAlignsAtIndent() throws IOException {
        final PrintOptions options = PrintOptions.defaults().withTabs(true);
        final Indentation indentation = Indentation.root(0)
                .align(2, options)
                .indent(options);

        assertAll(
                () -> assertThat(indentation).isEqualTo(new Indentation(0, 2, 0, 0)),
                () -> assertThat(indentation.width(4)).isEqualTo(8L),
                () -> assertThat(render(indentation)).isEqualTo("\t\t"));
    }

    @Test
    @DisplayName("bounds reject negative roots invalid aligns and invalid tab widths")
    void countersValidateBounds() {
        final PrintOptions options = PrintOptions.defaults();
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Indentation.root(-1)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Indentation.root(0).align(0, options))
                        .withMessage("spaces must be in [1, 1000]: 0"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Indentation.root(0).align(1_001, options))
                        .withMessage("spaces must be in [1, 1000]: 1001"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Indentation.root(0).width(0))
                        .withMessage("tabWidth must be in [1, 16]: 0"));
    }

    @Test
    @Timeout(60)
    @DisplayName("three million aligned levels retain long counters without overflow")
    void deepAlignmentUsesLongCounters() {
        final PrintOptions options = PrintOptions.defaults().withTabs(true);
        Indentation indentation = Indentation.root(0);
        for (int level = 0; level < 3_000_000; level++) {
            indentation = indentation.align(1_000, options);
        }
        final Indentation completed = indentation;
        assertAll(
                () -> assertThat(completed.spaces()).isEqualTo(3_000_000_000L),
                () -> assertThat(completed.pendingAligns()).isEqualTo(3_000_000L),
                () -> assertThat(completed.width(4)).isEqualTo(3_000_000_000L));
    }

    /**
     * Renders one manageable indentation to a string.
     *
     * @param indentation the indentation to render
     * @return its exact characters
     * @throws IOException if the string builder rejects an append
     */
    @NotNull
    private static String render(@NotNull final Indentation indentation) throws IOException {
        final StringBuilder result = new StringBuilder();
        indentation.appendTo(result);
        return result.toString();
    }
}
