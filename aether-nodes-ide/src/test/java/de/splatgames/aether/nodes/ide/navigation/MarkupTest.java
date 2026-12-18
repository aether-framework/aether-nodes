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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies markup factories, value semantics and bounded rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MarkupTest {

    @Test
    @DisplayName("constructs plain text and Markdown including empty values")
    void constructsMarkupKinds() {
        assertThat(Markup.plaintext("word b")).isEqualTo(new Markup(MarkupKind.PLAINTEXT, "word b"));
        assertThat(Markup.markdown("**word**")).isEqualTo(new Markup(MarkupKind.MARKDOWN, "**word**"));
        assertThat(Markup.plaintext("").value()).isEmpty();
    }

    @Test
    @DisplayName("rejects null components and factory values")
    void rejectsNulls() {
        assertThatNullPointerException().isThrownBy(() -> new Markup(null, "value")).withMessage("kind");
        assertThatNullPointerException().isThrownBy(() -> new Markup(MarkupKind.PLAINTEXT, null))
                .withMessage("value");
        assertThatNullPointerException().isThrownBy(() -> Markup.plaintext(null)).withMessage("value");
        assertThatNullPointerException().isThrownBy(() -> Markup.markdown(null)).withMessage("value");
    }

    @Test
    @DisplayName("hashes kinds deterministically and renders without content")
    void hashesAndRendersBoundedly() {
        final Markup plain = Markup.plaintext("word b");
        final Markup markdown = Markup.markdown("word b");
        final Markup large = Markup.plaintext("secret".repeat(174_763));

        assertThat(plain.hashCode()).isEqualTo(-782_094_132);
        assertThat(markdown.hashCode()).isEqualTo(-782_094_101);
        assertThat(plain.toString()).isEqualTo("Markup[PLAINTEXT, 6 chars]");
        assertThat(large.toString()).isEqualTo("Markup[PLAINTEXT, 1048578 chars]").doesNotContain("secret");
    }
}
