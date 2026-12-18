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
package de.splatgames.aether.nodes.lsp.protocol.symbol;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.lsp.protocol.LspLocation;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies flat symbol-information validation and wire shape.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspSymbolInformationTest {

    @Test
    @DisplayName("symbol information round-trips full and minimal protocol forms")
    void roundTripsWireForms() {
        final LspRange range = range();
        final LspLocation location = new LspLocation("file:///x", range);
        final LspSymbolInformation full =
                new LspSymbolInformation("k", 20, List.of(1), true, location, "ns");
        final LspSymbolInformation minimal =
                new LspSymbolInformation("k", 1, List.of(), false, location, null);
        final String rangeJson = "{\"start\":{\"line\":0,\"character\":0},"
                + "\"end\":{\"line\":0,\"character\":1}}";
        final String locationJson = "{\"uri\":\"file:///x\",\"range\":" + rangeJson + '}';
        final String fullJson = "{\"name\":\"k\",\"kind\":20,\"tags\":[1],\"containerName\":\"ns\","
                + "\"deprecated\":true,\"location\":" + locationJson + '}';
        final String minimalJson = "{\"name\":\"k\",\"kind\":1,\"location\":" + locationJson + '}';

        assertAll(
                () -> assertThat(Json.write(LspSymbolInformation.CODEC.encode(full))).isEqualTo(fullJson),
                () -> assertThat(LspSymbolInformation.CODEC.decode(Json.parse(fullJson))).isEqualTo(full),
                () -> assertThat(Json.write(LspSymbolInformation.CODEC.encode(minimal))).isEqualTo(minimalJson),
                () -> assertThat(LspSymbolInformation.CODEC.decode(Json.parse(minimalJson))).isEqualTo(minimal),
                () -> assertThat(minimal.deprecated()).isFalse(),
                () -> assertThat(full.toString()).isEqualTo("LspSymbolInformation[name=\"k\", kind=20, tags=[1], "
                        + "deprecated=true, location=LspLocation[uri=\"file:///x\", range=" + range
                        + "], containerName=\"ns\"]"));
    }

    @Test
    @DisplayName("symbol information rejects invalid closed kinds and tags with member paths")
    void rejectsInvalidWireValues() {
        final String rangeJson = "{\"start\":{\"line\":0,\"character\":0},"
                + "\"end\":{\"line\":0,\"character\":1}}";
        final String locationJson = "{\"uri\":\"file:///x\",\"range\":" + rangeJson + '}';

        assertAll(
                () -> assertThatThrownBy(() -> LspSymbolInformation.CODEC.decode(Json.parse(
                                "{\"name\":\"k\",\"kind\":27,\"location\":" + locationJson + '}')))
                        .hasMessage("expected a SymbolKind in [1, 26], found 27 at /kind"),
                () -> assertThatThrownBy(() -> LspSymbolInformation.CODEC.decode(Json.parse(
                                "{\"name\":\"k\",\"kind\":1,\"tags\":[2],\"location\":"
                                        + locationJson + '}')))
                        .hasMessage("expected a SymbolTag in [1, 1], found 2 at /tags/0"));
    }

    @Test
    @DisplayName("symbol information validates components and copies tags")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void validatesAndCopies() {
        final LspLocation location = new LspLocation("file:///x", range());
        final List<Integer> tags = new ArrayList<>();
        tags.add(1);
        final LspSymbolInformation value =
                new LspSymbolInformation("k", 1, tags, false, location, null);
        tags.clear();

        assertAll(
                () -> assertThat(value.tags()).containsExactly(1),
                () -> assertThatThrownBy(() -> value.tags().add(1))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspSymbolInformation(null, 1, List.of(), false, location, null))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspSymbolInformation("k", 1, null, false, location, null))
                        .withMessage("tags"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LspSymbolInformation("k", 1, List.of(), false, null, null))
                        .withMessage("location"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new LspSymbolInformation("k", 0, List.of(), false, location, null))
                        .withMessage("kind must be in [1, 26]: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new LspSymbolInformation("k", 27, List.of(), false, location, null))
                        .withMessage("kind must be in [1, 26]: 27"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new LspSymbolInformation("k", 1, List.of(2), false, location, null))
                        .withMessage("tag must be in [1, 1]: 2"));
    }

    @Test
    @DisplayName("deprecated participates in equality and hash codes")
    void includesDeprecatedInValueSemantics() {
        final LspLocation location = new LspLocation("file:///x", range());
        final LspSymbolInformation current =
                new LspSymbolInformation("k", 1, List.of(), false, location, null);
        final LspSymbolInformation deprecated =
                new LspSymbolInformation("k", 1, List.of(), true, location, null);

        assertAll(
                () -> assertThat(current).isNotEqualTo(deprecated),
                () -> assertThat(current.hashCode()).isNotEqualTo(deprecated.hashCode()));
    }

    @Test
    @DisplayName("symbol information descriptions bound document-sized names")
    void boundsDocumentSizedName() {
        final LspSymbolInformation value = new LspSymbolInformation(
                "x".repeat(1_000_000), 1, List.of(), false,
                new LspLocation("file:///x", range()), null);

        assertThat(value.toString()).hasSizeLessThan(1_000);
    }

    /**
     * Returns the fixed one-character range used by protocol literals.
     *
     * @return immutable range from zero through one
     */
    @NotNull
    private static LspRange range() {
        return new LspRange(new LspPosition(0, 0), new LspPosition(0, 1));
    }
}
