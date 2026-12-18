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
package de.splatgames.aether.nodes.lsp.protocol;

import de.splatgames.aether.nodes.json.Json;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies LSP location validation and wire shape.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspLocationTest {

    @Test
    @DisplayName("location descriptions bound document-sized URIs")
    void boundsDocumentSizedUri() {
        final LspLocation location = new LspLocation(
                "x".repeat(1_000_000), new LspRange(new LspPosition(0, 0), new LspPosition(0, 0)));

        assertThat(location.toString()).hasSizeLessThan(450);
    }

    @Test
    @DisplayName("location rejects null components and round trips its exact shape")
    void validatesAndRoundTrips() {
        final LspRange range = new LspRange(new LspPosition(1, 2), new LspPosition(3, 4));
        final LspLocation location = new LspLocation("file:///x", range);
        final String json = "{\"uri\":\"file:///x\",\"range\":{"
                + "\"start\":{\"line\":1,\"character\":2},"
                + "\"end\":{\"line\":3,\"character\":4}}}";

        assertAll(
                () -> assertThat(Json.write(LspLocation.CODEC.encode(location))).isEqualTo(json),
                () -> assertThat(LspLocation.CODEC.decode(Json.parse(json))).isEqualTo(location),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspLocation(null, range))
                        .withMessage("uri"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspLocation("file:///x", null))
                        .withMessage("range"));
    }
}
