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
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.nodes.lsp.ClientCapabilities;
import de.splatgames.aether.nodes.lsp.LspTestLanguage;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.hint.LspInlayHint;
import de.splatgames.aether.nodes.lsp.protocol.hint.LspInlayHintParams;
import de.splatgames.aether.nodes.lsp.protocol.lifecycle.ServerCapabilitiesBuilder;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspMarkupContent;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Checks inlay-hint codecs and the capability against both official meta models.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class InlayHintConformanceTest {

    @TestFactory
    @NotNull
    List<DynamicTest> hintCasesConform() {
        return cases().stream()
                .map(testCase -> DynamicTest.dynamicTest(
                        testCase.type().getSimpleName(), () -> MetaModelAssertions.assertConforms(testCase)))
                .toList();
    }

    @Test
    @DisplayName("both forms of the capability conform to both models")
    void capabilityConforms() {
        final JsonObject type = JsonObject.builder().put("kind", "reference").put("name", "ServerCapabilities").build();
        for (final JsonObject client : List.of(
                ClientCapabilityPresets.vscodeLike(), ClientCapabilityPresets.minimal())) {
            final JsonObject capabilities = ServerCapabilitiesBuilder.of(
                    LspTestLanguage.hintFeatures(), ClientCapabilities.of(client)).build();

            assertThat(capabilities.has("inlayHintProvider")).isTrue();
            assertThat(MetaModel.v317().check(capabilities, type, "")).isEmpty();
            assertThat(MetaModel.v317().postBaselinePaths(capabilities, type)).isEmpty();
            assertThat(MetaModel.v318().check(capabilities, type, "")).isEmpty();
        }
    }

    @Test
    @DisplayName("a tooltip has two wire forms, a label only one, and the summary shows no text")
    void readsForms() {
        final String start = "{\"position\":{\"line\":0,\"character\":3},\"label\":\"secret\"";

        final LspInlayHint plain = LspInlayHint.CODEC.decode(Json.parse(start + ",\"tooltip\":\"t\"}"));
        assertThat(plain.tooltip()).isEqualTo(LspMarkupContent.plainText("t"));
        assertThat(Json.write(LspInlayHint.CODEC.encode(plain))).isEqualTo(start + ",\"tooltip\":\"t\"}");
        final LspInlayHint object = LspInlayHint.CODEC.decode(Json.parse(
                start + ",\"tooltip\":{\"kind\":\"plaintext\",\"value\":\"t\"}}"));
        assertThat(object).as("the same tooltip").isEqualTo(plain);
        assertThat(plain).hasToString("LspInlayHint[position=" + new LspPosition(0, 3) + ", kind=null]");

        assertThatExceptionOfType(JsonDecodeException.class).isThrownBy(() -> LspInlayHint.CODEC.decode(Json.parse(
                "{\"position\":{\"line\":0,\"character\":3},\"label\":[{\"value\":\"a\"}]}")))
                .withMessage("expected a string, found an array at /label");
        assertThatExceptionOfType(JsonDecodeException.class).isThrownBy(() -> LspInlayHint.CODEC.decode(Json.parse(
                start + ",\"kind\":3}"))).withMessage("expected a InlayHintKind in [1, 2], found 3 at /kind");
    }

    @Test
    @DisplayName("a missing component and an unknown kind are refused")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsInvalidComponents() {
        final LspPosition zero = new LspPosition(0, 0);
        assertThatNullPointerException().isThrownBy(() -> new LspInlayHint(null, "a", null, null, false, false, null))
                .withMessage("position");
        assertThatNullPointerException().isThrownBy(() -> new LspInlayHint(zero, null, null, null, false, false, null))
                .withMessage("label");
        for (final int kind : new int[] {0, 3}) {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> new LspInlayHint(zero, "a", kind, null, false, false, null))
                    .withMessage("kind must be in [1, 2]: " + kind);
        }
        assertThatNullPointerException().isThrownBy(() -> new LspInlayHintParams(null, new LspRange(zero, zero)))
                .withMessage("textDocument");
        assertThatNullPointerException()
                .isThrownBy(() -> new LspInlayHintParams(new LspTextDocumentIdentifier("a"), null))
                .withMessage("range");
    }

    /**
     * Returns the explicit inlay-hint coverage table.
     *
     * @return immutable conformance cases
     */
    @NotNull
    public static List<ConformanceCase<?>> cases() {
        final LspPosition zero = new LspPosition(0, 0);
        return List.of(
                new ConformanceCase<>(LspInlayHintParams.class,
                        "InlayHintParams", "InlayHintParams", LspInlayHintParams.CODEC,
                        new LspInlayHintParams(new LspTextDocumentIdentifier("file:///full.lang"),
                                new LspRange(new LspPosition(1, 2), new LspPosition(3, 4))),
                        new LspInlayHintParams(new LspTextDocumentIdentifier(""), new LspRange(zero, zero)),
                        Map.of("workDoneToken", "progress tokens are outside the protocol basis",
                                "partialResultToken", "progress tokens are outside the protocol basis"), Set.of()),
                new ConformanceCase<>(LspInlayHint.class,
                        "InlayHint", "InlayHint", LspInlayHint.CODEC,
                        new LspInlayHint(new LspPosition(1, 2), ": int", LspInlayHint.TYPE,
                                LspMarkupContent.markdown("**int**"), true, true,
                                JsonObject.builder().put("an", 1).build()),
                        new LspInlayHint(zero, "", null, null, false, false, null),
                        Map.of("textEdits", "accepting a hint into the text is outside the protocol basis"),
                        Set.of()));
    }
}
