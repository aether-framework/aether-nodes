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
package de.splatgames.aether.nodes.lsp.protocol.diagnostic;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonBoolean;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.lsp.protocol.LspLocation;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies diagnostic normalization, closed values, raw data, hashing, and bounded rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspDiagnosticTest {

    @Test
    @DisplayName("full diagnostic encodes literally and round-trips")
    void roundTripsFullDiagnostic() {
        final LspDiagnostic value = fullDiagnostic();
        final String json = "{\"range\":{\"start\":{\"line\":1,\"character\":2},"
                + "\"end\":{\"line\":3,\"character\":4}},\"severity\":1,\"code\":\"E1\","
                + "\"codeDescription\":{\"href\":\"https://x\"},\"source\":\"conf\",\"message\":\"m\","
                + "\"tags\":[1],\"relatedInformation\":[{\"location\":{\"uri\":\"file:///x\","
                + "\"range\":{\"start\":{\"line\":1,\"character\":2},"
                + "\"end\":{\"line\":3,\"character\":4}}},\"message\":\"related\"}],\"data\":{\"k\":1}}";
        assertAll(
                () -> assertThat(Json.write(LspDiagnostic.CODEC.encode(value))).isEqualTo(json),
                () -> assertThat(LspDiagnostic.CODEC.decode(Json.parse(json))).isEqualTo(value));
    }

    @Test
    @DisplayName("diagnostic normalizes integer code and omits empty optional lists")
    void normalizesCodesAndEmptyLists() {
        final String prefix = "{\"range\":{\"start\":{\"line\":0,\"character\":0},"
                + "\"end\":{\"line\":0,\"character\":0}},";
        final LspDiagnostic positive = LspDiagnostic.CODEC.decode(
                Json.parse(prefix + "\"code\":42,\"message\":\"m\"}"));
        final LspDiagnostic negative = LspDiagnostic.CODEC.decode(
                Json.parse(prefix + "\"code\":-7,\"message\":\"m\"}"));
        final String encoded = Json.write(LspDiagnostic.CODEC.encode(positive));
        assertAll(
                () -> assertThat(positive.code()).isEqualTo("42"),
                () -> assertThat(negative.code()).isEqualTo("-7"),
                () -> assertThat(encoded).contains("\"code\":\"42\"")
                        .doesNotContain("tags", "relatedInformation"),
                () -> assertThat(LspDiagnostic.CODEC.decode(Json.parse(prefix + "\"data\":null,\"message\":\"m\"}"))
                        .data()).isSameAs(JsonNull.INSTANCE));
    }

    @Test
    @DisplayName("diagnostic failures retain precise member paths")
    void rejectsInvalidWireValues() {
        final String prefix = "{\"range\":{\"start\":{\"line\":0,\"character\":0},"
                + "\"end\":{\"line\":0,\"character\":0}},";
        assertAll(
                () -> assertThatThrownBy(() -> LspDiagnostic.CODEC.decode(Json.parse(
                                prefix + "\"severity\":5,\"message\":\"m\"}")))
                        .hasMessage("expected a DiagnosticSeverity in [1, 4], found 5 at /severity"),
                () -> assertThatThrownBy(() -> LspDiagnostic.CODEC.decode(Json.parse(
                                prefix + "\"code\":true,\"message\":\"m\"}")))
                        .hasMessage("expected an integer or a string, found a boolean at /code"),
                () -> assertThatThrownBy(() -> LspDiagnostic.CODEC.decode(Json.parse(
                                prefix + "\"code\":1.5,\"message\":\"m\"}")))
                        .hasMessage("expected an integer, found 1.5 at /code"),
                () -> assertThatThrownBy(() -> LspDiagnostic.CODEC.decode(Json.parse(
                                prefix + "\"tags\":[1,3],\"message\":\"m\"}")))
                        .hasMessage("expected a DiagnosticTag in [1, 2], found 3 at /tags/1"),
                () -> assertThatThrownBy(() -> LspDiagnostic.CODEC.decode(Json.parse(
                                prefix + "\"message\":{\"kind\":\"plaintext\",\"value\":\"m\"}}")))
                        .hasMessage("expected a string, found an object at /message"),
                () -> assertThatThrownBy(() -> LspDiagnostic.CODEC.decode(Json.parse(
                                prefix + "\"codeDescription\":{},\"message\":\"m\"}")))
                        .hasMessage("missing required member at /codeDescription/href"));
    }

    @Test
    @DisplayName("diagnostic construction copies lists and validates closed values")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void validatesAndCopiesLists() {
        final List<Integer> tags = new ArrayList<>(List.of(1));
        final List<LspRelatedInformation> related = new ArrayList<>();
        final LspDiagnostic value = new LspDiagnostic(zeroRange(), 1, null, null, null, "m", tags, related, null);
        tags.clear();
        assertAll(
                () -> assertThat(value.tags()).containsExactly(1),
                () -> assertThatNullPointerException().isThrownBy(() -> new LspDiagnostic(
                                null, null, null, null, null, "m", List.of(), List.of(), null))
                        .withMessage("range"),
                () -> assertThatNullPointerException().isThrownBy(() -> new LspDiagnostic(
                                zeroRange(), null, null, null, null, null, List.of(), List.of(), null))
                        .withMessage("message"),
                () -> assertThatNullPointerException().isThrownBy(() -> new LspDiagnostic(
                                zeroRange(), null, null, null, null, "m", null, List.of(), null))
                        .withMessage("tags"),
                () -> assertThatNullPointerException().isThrownBy(() -> new LspDiagnostic(
                                zeroRange(), null, null, null, null, "m", List.of(), null, null))
                        .withMessage("relatedInformation"),
                () -> assertThatThrownBy(() -> value.tags().add(2))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new LspDiagnostic(
                                zeroRange(), 5, null, null, null, "m", List.of(), List.of(), null))
                        .withMessage("severity must be in [1, 4]: 5"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new LspDiagnostic(
                                zeroRange(), null, null, null, null, "m", List.of(3), List.of(), null))
                        .withMessage("tag must be in [1, 2]: 3"));
    }

    @Test
    @DisplayName("diagnostic descriptions bound nested related-information messages")
    void boundsRelatedInformationMessages() {
        final LspDiagnostic value = new LspDiagnostic(
                zeroRange(),
                null,
                null,
                null,
                null,
                "message",
                List.of(),
                List.of(new LspRelatedInformation(
                        new LspLocation("file:///related", zeroRange()), "x".repeat(1_000_000))),
                null);

        assertThat(value.toString()).hasSizeLessThan(800);
    }

    @Test
    @DisplayName("diagnostic raw-data hashes are deterministic and well distributed")
    void hashesRawDataDeterministically() {
        final LspDiagnostic truth = minimal(JsonBoolean.TRUE);
        final LspDiagnostic nil = minimal(JsonNull.INSTANCE);
        final Set<Integer> hashes = new HashSet<>();
        for (int value = 0; value < 256; value++) {
            hashes.add(minimal(JsonNumber.of(value)).hashCode());
        }
        assertAll(
                () -> assertThat(truth.hashCode()).isEqualTo(3_249_442),
                () -> assertThat(nil.hashCode()).isEqualTo(1_856_437_439),
                () -> assertThat(hashes).hasSizeGreaterThanOrEqualTo(250),
                () -> assertThat(new LspDiagnostic(
                        zeroRange(), null, null, null, null, "x".repeat(1_000),
                        List.of(1, 2, 1, 2), List.of(), null).toString()).hasSizeLessThan(700));
    }

    /**
     * Creates a full diagnostic sample.
     *
     * @return full diagnostic
     */
    @org.jetbrains.annotations.NotNull
    private static LspDiagnostic fullDiagnostic() {
        final LspRange range = new LspRange(new LspPosition(1, 2), new LspPosition(3, 4));
        return new LspDiagnostic(
                range, 1, "E1", "https://x", "conf", "m", List.of(1),
                List.of(new LspRelatedInformation(new LspLocation("file:///x", range), "related")),
                JsonObject.builder().put("k", 1).build());
    }

    /**
     * Creates a minimal diagnostic with selected raw data.
     *
     * @param data raw diagnostic data
     * @return diagnostic
     */
    @org.jetbrains.annotations.NotNull
    private static LspDiagnostic minimal(
            @org.jetbrains.annotations.NotNull final de.splatgames.aether.nodes.json.JsonValue data) {
        return new LspDiagnostic(zeroRange(), null, null, null, null, "m", List.of(), List.of(), data);
    }

    /**
     * Returns a zero-width range.
     *
     * @return zero-width range
     */
    @org.jetbrains.annotations.NotNull
    private static LspRange zeroRange() {
        return new LspRange(new LspPosition(0, 0), new LspPosition(0, 0));
    }
}
