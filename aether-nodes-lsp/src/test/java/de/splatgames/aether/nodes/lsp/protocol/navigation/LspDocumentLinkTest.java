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
import de.splatgames.aether.nodes.json.JsonBoolean;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies document-link optional members, raw data, and deterministic hashing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspDocumentLinkTest {

    @Test
    @DisplayName("document links round-trip full and minimal forms")
    void roundTripsWireForms() {
        final LspDocumentLink value = new LspDocumentLink(
                range(), "https://example.test", "open", JsonObject.builder().put("id", 1).build());
        final String json = "{\"range\":{\"start\":{\"line\":0,\"character\":0},"
                + "\"end\":{\"line\":0,\"character\":0}},\"target\":\"https://example.test\","
                + "\"tooltip\":\"open\",\"data\":{\"id\":1}}";
        assertAll(
                () -> assertThat(Json.write(LspDocumentLink.CODEC.encode(value))).isEqualTo(json),
                () -> assertThat(LspDocumentLink.CODEC.decode(Json.parse(json))).isEqualTo(value),
                () -> assertThat(Json.write(LspDocumentLink.CODEC.encode(
                        new LspDocumentLink(range(), null, null, null))))
                        .doesNotContain("target", "tooltip", "data"),
                () -> assertThat(LspDocumentLink.CODEC.decode(Json.parse(
                        "{\"range\":{\"start\":{\"line\":0,\"character\":0},"
                                + "\"end\":{\"line\":0,\"character\":0}},\"data\":null}"))
                        .data()).isSameAs(JsonNull.INSTANCE));
    }

    @Test
    @DisplayName("document link raw-data hashes are deterministic and distributed")
    void hashesRawDataDeterministically() {
        final Set<Integer> hashes = new HashSet<>();
        for (int value = 0; value < 256; value++) {
            hashes.add(link(JsonNumber.of(value)).hashCode());
        }
        assertAll(
                () -> assertThat(link(JsonBoolean.TRUE).hashCode()).isEqualTo(1_231),
                () -> assertThat(link(JsonNull.INSTANCE).hashCode()).isEqualTo(1_853_189_228),
                () -> assertThat(hashes).hasSizeGreaterThanOrEqualTo(250));
    }


    @Test
    @DisplayName("document links reject a null range")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullRange() {
        assertThatNullPointerException()
                .isThrownBy(() -> new LspDocumentLink(null, null, null, null))
                .withMessage("range");
    }

    /**
     * Creates a minimal link with selected raw data.
     *
     * @param data raw data
     * @return link
     */
    @org.jetbrains.annotations.NotNull
    private static LspDocumentLink link(
            @org.jetbrains.annotations.NotNull final de.splatgames.aether.nodes.json.JsonValue data) {
        return new LspDocumentLink(range(), null, null, data);
    }

    /**
     * Returns a zero-width range.
     *
     * @return range
     */
    @org.jetbrains.annotations.NotNull
    private static LspRange range() {
        return new LspRange(new LspPosition(0, 0), new LspPosition(0, 0));
    }
}
