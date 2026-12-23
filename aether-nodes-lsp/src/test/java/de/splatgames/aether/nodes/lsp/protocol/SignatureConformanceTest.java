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
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspMarkupContent;
import de.splatgames.aether.nodes.lsp.protocol.signature.LspParameterInformation;
import de.splatgames.aether.nodes.lsp.protocol.signature.LspSignatureHelp;
import de.splatgames.aether.nodes.lsp.protocol.signature.LspSignatureHelpParams;
import de.splatgames.aether.nodes.lsp.protocol.signature.LspSignatureInformation;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Checks the signature help codecs against both official meta models.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class SignatureConformanceTest {

    @TestFactory
    @NotNull
    List<DynamicTest> signatureCasesConform() {
        return cases().stream()
                .map(testCase -> DynamicTest.dynamicTest(
                        testCase.type().getSimpleName(), () -> MetaModelAssertions.assertConforms(testCase)))
                .toList();
    }

    @Test
    @DisplayName("an explicit null for the active parameter is valid in 3.18 only and comes back")
    void encodesNoActiveParameter() {
        final LspSignatureHelp help = new LspSignatureHelp(List.of(), 0, null, true);
        final JsonObject json = (JsonObject) LspSignatureHelp.CODEC.encode(help);
        final JsonObject type = JsonObject.builder().put("kind", "reference").put("name", "SignatureHelp").build();

        assertThat(Json.write(json)).isEqualTo("{\"signatures\":[],\"activeSignature\":0,\"activeParameter\":null}");
        assertThat(LspSignatureHelp.CODEC.decode(json)).isEqualTo(help);
        assertThat(MetaModel.v318().check(json, type, "")).isEmpty();
        assertThat(MetaModel.v317().check(json, type, "")).isNotEmpty();
        assertThatIllegalArgumentException().isThrownBy(() -> new LspSignatureHelp(List.of(), 0, 1, true))
                .withMessage("a parameter cannot be active and declared absent");
        assertThatIllegalArgumentException().isThrownBy(() -> new LspSignatureHelp(List.of(), -1, null, false))
                .withMessage("activeSignature must not be negative: -1");
    }

    @Test
    @DisplayName("a parameter label is a text or a pair of ascending offsets")
    void decodesParameterLabels() {
        assertThat(LspParameterInformation.CODEC.decode(Json.parse("{\"label\":[1,3]}")))
                .isEqualTo(LspParameterInformation.ofOffsets(TextRange.of(1, 3), null));
        assertThat(LspParameterInformation.CODEC.decode(Json.parse("{\"label\":\"a\"}")))
                .isEqualTo(LspParameterInformation.ofText("a", null));
        for (final String label : List.of("[]", "[1]", "[3,1]", "[1,2,3]", "[-1,2]", "[\"a\",2]", "7", "null")) {
            assertThatThrownBy(() -> LspParameterInformation.CODEC.decode(Json.parse("{\"label\":" + label + '}')))
                    .as(label).isInstanceOf(JsonDecodeException.class).hasMessageContaining("/label");
        }
        assertThatIllegalArgumentException().isThrownBy(() -> new LspParameterInformation(null, null, null));
        assertThatIllegalArgumentException().isThrownBy(
                () -> new LspParameterInformation("a", TextRange.of(0, 1), null));
    }

    @Test
    @DisplayName("descriptions leave out the texts")
    void describesWithoutUserText() {
        final LspParameterInformation parameter = LspParameterInformation.ofText("hidden", null);
        final LspSignatureInformation signature = new LspSignatureInformation(
                "hidden", LspMarkupContent.plainText("hidden"), List.of(parameter));

        assertThat(parameter).hasToString("LspParameterInformation[text]");
        assertThat(signature).hasToString("LspSignatureInformation[labelLength=6, parameters=1]");
        assertThat(new LspSignatureHelp(List.of(signature), 0, 0, false)).hasToString("LspSignatureHelp[signatures=1, "
                + "activeSignature=0, activeParameter=0, noActiveParameter=false]");
        assertThat(new LspSignatureHelpParams.Context(3, null, true, Json.parse("{\"hidden\":1}")))
                .hasToString("Context[triggerKind=3, isRetrigger=true]");
    }

    /**
     * Returns the signature help coverage table.
     *
     * @return immutable conformance cases
     */
    @NotNull
    public static List<ConformanceCase<?>> cases() {
        final LspParameterInformation parameter =
                LspParameterInformation.ofOffsets(TextRange.of(2, 3), LspMarkupContent.markdown("**a**"));
        final LspSignatureInformation signature = new LspSignatureInformation(
                "f(a)", LspMarkupContent.markdown("*f*"), List.of(parameter));
        final LspSignatureInformation plain = new LspSignatureInformation("", null, List.of());
        final LspSignatureHelp help = new LspSignatureHelp(List.of(signature, plain), 1, 0, false);
        return List.of(
                new ConformanceCase<>(LspSignatureHelpParams.class, "SignatureHelpParams", "SignatureHelpParams",
                        LspSignatureHelpParams.CODEC,
                        new LspSignatureHelpParams(new LspTextDocumentIdentifier("file:///full.lang"),
                                new LspPosition(1, 2), new LspSignatureHelpParams.Context(
                                        2, "(", true, LspSignatureHelp.CODEC.encode(help))),
                        new LspSignatureHelpParams(new LspTextDocumentIdentifier(""), new LspPosition(0, 0), null),
                        Map.of("workDoneToken", "progress tokens are outside the protocol basis"), Set.of()),
                new ConformanceCase<>(LspParameterInformation.class, "ParameterInformation", "ParameterInformation",
                        LspParameterInformation.CODEC, parameter, LspParameterInformation.ofText("", null),
                        Map.of(), Set.of()),
                new ConformanceCase<>(LspSignatureInformation.class, "SignatureInformation", "SignatureInformation",
                        LspSignatureInformation.CODEC, signature, plain,
                        Map.of("activeParameter", "sent once for the active signature"), Set.of()),
                new ConformanceCase<>(LspSignatureHelp.class, "SignatureHelp", "SignatureHelp",
                        LspSignatureHelp.CODEC, help, new LspSignatureHelp(List.of(), null, null, false),
                        Map.of(), Set.of()));
    }
}
