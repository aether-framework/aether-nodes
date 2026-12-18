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
package de.splatgames.aether.nodes.lsp.protocol.navigation;

import de.splatgames.aether.nodes.json.Json;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies closed markup kinds, factories, codecs, and bounded rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspMarkupContentTest {

    @Test
    @DisplayName("markup factories encode closed kinds literally")
    void factoriesRoundTrip() {
        final LspMarkupContent plain = LspMarkupContent.plainText("text");
        final LspMarkupContent markdown = LspMarkupContent.markdown("**text**");
        assertAll(
                () -> assertThat(Json.write(LspMarkupContent.CODEC.encode(plain)))
                        .isEqualTo("{\"kind\":\"plaintext\",\"value\":\"text\"}"),
                () -> assertThat(LspMarkupContent.CODEC.decode(LspMarkupContent.CODEC.encode(markdown)))
                        .isEqualTo(markdown),
                () -> assertThat(LspMarkupContent.markdown("x".repeat(1_000)).toString())
                        .hasSizeLessThan(400));
    }

    @Test
    @DisplayName("markup kinds are closed and case-sensitive")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsUnknownKinds() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspMarkupContent(null, "x"))
                        .withMessage("kind"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspMarkupContent(LspMarkupContent.PLAINTEXT, null))
                        .withMessage("value"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new LspMarkupContent("html", "x"))
                        .withMessage("kind must be in [plaintext, markdown]: html"),
                () -> assertThatThrownBy(() -> LspMarkupContent.CODEC.decode(
                                Json.parse("{\"kind\":\"Markdown\",\"value\":\"x\"}")))
                        .hasMessage("expected a MarkupKind in [plaintext, markdown], found \"Markdown\" at /kind"));
    }
}
