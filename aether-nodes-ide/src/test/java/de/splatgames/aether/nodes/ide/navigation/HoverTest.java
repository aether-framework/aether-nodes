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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies immutable hover values and bounded summaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class HoverTest {

    @Test
    @DisplayName("retains a range independent of the requested caret")
    void retainsComponents() {
        final Hover hover = new Hover(TextRange.of(11, 12), Markup.plaintext("word b"));

        assertThat(hover.range()).isEqualTo(TextRange.of(11, 12));
        assertThat(hover.contents()).isEqualTo(Markup.plaintext("word b"));
        assertThat(hover.toString()).isEqualTo("Hover[range=[11, 12), Markup[PLAINTEXT, 6 chars]]");
    }

    @Test
    @DisplayName("rejects null range and contents")
    void rejectsNulls() {
        assertThatNullPointerException().isThrownBy(() -> new Hover(null, Markup.plaintext("x")))
                .withMessage("range");
        assertThatNullPointerException().isThrownBy(() -> new Hover(TextRange.of(0, 0), null))
                .withMessage("contents");
    }
}
