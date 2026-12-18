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
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies LSP location-link validation and wire shape.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspLocationLinkTest {

    @Test
    @DisplayName("location links round-trip full and minimal protocol forms")
    void roundTripsWireForms() {
        final LspRange origin = new LspRange(new LspPosition(1, 2), new LspPosition(1, 3));
        final LspRange target = new LspRange(new LspPosition(3, 4), new LspPosition(5, 6));
        final LspRange selection = new LspRange(new LspPosition(3, 4), new LspPosition(3, 5));
        final LspLocationLink full = new LspLocationLink(origin, "file:///x", target, selection);
        final LspLocationLink minimal = new LspLocationLink(null, "file:///x", target, selection);
        final String originJson = "{\"start\":{\"line\":1,\"character\":2},"
                + "\"end\":{\"line\":1,\"character\":3}}";
        final String targetJson = "{\"start\":{\"line\":3,\"character\":4},"
                + "\"end\":{\"line\":5,\"character\":6}}";
        final String selectionJson = "{\"start\":{\"line\":3,\"character\":4},"
                + "\"end\":{\"line\":3,\"character\":5}}";
        final String fullJson = "{\"originSelectionRange\":" + originJson + ",\"targetUri\":\"file:///x\","
                + "\"targetRange\":" + targetJson + ",\"targetSelectionRange\":" + selectionJson + '}';
        final String minimalJson = "{\"targetUri\":\"file:///x\",\"targetRange\":" + targetJson
                + ",\"targetSelectionRange\":" + selectionJson + '}';

        assertAll(
                () -> assertThat(Json.write(LspLocationLink.CODEC.encode(full))).isEqualTo(fullJson),
                () -> assertThat(LspLocationLink.CODEC.decode(Json.parse(fullJson))).isEqualTo(full),
                () -> assertThat(Json.write(LspLocationLink.CODEC.encode(minimal))).isEqualTo(minimalJson),
                () -> assertThat(LspLocationLink.CODEC.decode(Json.parse(minimalJson))).isEqualTo(minimal));
    }

    @Test
    @DisplayName("location links reject missing target components")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullTargets() {
        final LspRange range = new LspRange(new LspPosition(0, 0), new LspPosition(0, 0));

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspLocationLink(null, null, range, range))
                        .withMessage("targetUri"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspLocationLink(null, "file:///x", null, range))
                        .withMessage("targetRange"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspLocationLink(null, "file:///x", range, null))
                        .withMessage("targetSelectionRange"));
    }

    @Test
    @DisplayName("location link descriptions bound document-sized URIs")
    void boundsDocumentSizedUri() {
        final LspRange range = new LspRange(new LspPosition(0, 0), new LspPosition(0, 0));
        final LspLocationLink link = new LspLocationLink(null, "x".repeat(1_000_000), range, range);

        assertThat(link.toString()).hasSizeLessThan(800);
    }
}
