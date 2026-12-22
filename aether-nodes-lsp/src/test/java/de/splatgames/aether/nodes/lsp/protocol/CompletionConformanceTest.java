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
import de.splatgames.aether.nodes.lsp.protocol.completion.LspCompletionItem;
import de.splatgames.aether.nodes.lsp.protocol.completion.LspCompletionList;
import de.splatgames.aether.nodes.lsp.protocol.completion.LspCompletionParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.formatting.LspTextEdit;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspMarkupContent;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Checks the completion codecs against both official meta models.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class CompletionConformanceTest {

    /**
     * Range from the start of the document to its second character.
     */
    @NotNull
    private static final LspRange REPLACE = new LspRange(new LspPosition(0, 0), new LspPosition(0, 2));

    /**
     * Range from the start of the document to its first character.
     */
    @NotNull
    private static final LspRange INSERT = new LspRange(new LspPosition(0, 0), new LspPosition(0, 1));

    /**
     * Empty range on the second line.
     */
    @NotNull
    private static final LspRange ELSEWHERE = new LspRange(new LspPosition(1, 0), new LspPosition(1, 0));

    @TestFactory
    @NotNull
    List<DynamicTest> completionCasesConform() {
        return cases().stream()
                .map(testCase -> DynamicTest.dynamicTest(
                        testCase.type().getSimpleName(), () -> MetaModelAssertions.assertConforms(testCase)))
                .toList();
    }

    @Test
    @DisplayName("an edit has one range or an insert and a replace range, and both shapes come back")
    void encodesBothEditShapes() {
        final LspTextEdit edit = new LspTextEdit(REPLACE, "ab");
        final LspCompletionItem one = LspCompletionItem.builder("a").textEdit(edit).build();
        final LspCompletionItem two = LspCompletionItem.builder("a").textEdit(edit, INSERT).build();

        assertThat(Json.write(LspCompletionItem.CODEC.encode(one))).isEqualTo("{\"label\":\"a\",\"textEdit\":{"
                + "\"range\":{\"start\":{\"line\":0,\"character\":0},\"end\":{\"line\":0,\"character\":2}},"
                + "\"newText\":\"ab\"}}");
        assertThat(Json.write(LspCompletionItem.CODEC.encode(two))).isEqualTo("{\"label\":\"a\",\"textEdit\":{"
                + "\"newText\":\"ab\","
                + "\"insert\":{\"start\":{\"line\":0,\"character\":0},\"end\":{\"line\":0,\"character\":1}},"
                + "\"replace\":{\"start\":{\"line\":0,\"character\":0},\"end\":{\"line\":0,\"character\":2}}}}");
        assertThat(LspCompletionItem.CODEC.decode(LspCompletionItem.CODEC.encode(one))).isEqualTo(one);
        assertThat(LspCompletionItem.CODEC.decode(LspCompletionItem.CODEC.encode(two))).isEqualTo(two)
                .hasSameHashCodeAs(two).isNotEqualTo(one);
    }

    @Test
    @DisplayName("additional edits are copied, leave the wire when there are none, and count for equality")
    void encodesAdditionalEdits() {
        final List<LspTextEdit> edits = new ArrayList<>(List.of(new LspTextEdit(ELSEWHERE, "use\n")));
        final LspCompletionItem item = LspCompletionItem.builder("a").additionalTextEdits(edits).build();
        final LspCompletionItem none = LspCompletionItem.builder("a").additionalTextEdits(List.of()).build();
        edits.clear();

        assertThat(Json.write(LspCompletionItem.CODEC.encode(item))).isEqualTo("{\"label\":\"a\","
                + "\"additionalTextEdits\":[{\"range\":{\"start\":{\"line\":1,\"character\":0},"
                + "\"end\":{\"line\":1,\"character\":0}},\"newText\":\"use\\n\"}]}");
        assertThat(Json.write(LspCompletionItem.CODEC.encode(none))).isEqualTo("{\"label\":\"a\"}");
        assertThat(LspCompletionItem.CODEC.decode(LspCompletionItem.CODEC.encode(item))).isEqualTo(item)
                .hasSameHashCodeAs(item).isNotEqualTo(none);
        assertThat(item.additionalTextEdits()).isUnmodifiable();
        assertThatThrownBy(() -> LspCompletionItem.CODEC.decode(
                Json.parse("{\"label\":\"a\",\"additionalTextEdits\":[{}]}")))
                .isInstanceOf(JsonDecodeException.class).hasMessageContaining("/additionalTextEdits/0");
    }

    @Test
    @DisplayName("only a snippet names its text format, and plain text may be named by the other side")
    void encodesSnippet() {
        final LspCompletionItem snippet = LspCompletionItem.builder("a").snippet(true).build();
        final LspCompletionItem plain = LspCompletionItem.builder("a").snippet(false).build();

        assertThat(Json.write(LspCompletionItem.CODEC.encode(snippet)))
                .isEqualTo("{\"label\":\"a\",\"insertTextFormat\":2}");
        assertThat(Json.write(LspCompletionItem.CODEC.encode(plain))).isEqualTo("{\"label\":\"a\"}");
        assertThat(LspCompletionItem.CODEC.decode(LspCompletionItem.CODEC.encode(snippet))).isEqualTo(snippet)
                .hasSameHashCodeAs(snippet).isNotEqualTo(plain);
        assertThat(LspCompletionItem.CODEC.decode(Json.parse("{\"label\":\"a\",\"insertTextFormat\":1}")))
                .isEqualTo(plain);
        assertThatThrownBy(() -> LspCompletionItem.CODEC.decode(
                Json.parse("{\"label\":\"a\",\"insertTextFormat\":3}")))
                .isInstanceOf(JsonDecodeException.class).hasMessageContaining("/insertTextFormat");
    }

    @Test
    @DisplayName("closed values are checked by the builder and by the codec")
    void rejectsValuesOutsideClosedSets() {
        assertThatIllegalArgumentException().isThrownBy(() -> LspCompletionItem.builder("a").kind(0))
                .withMessage("kind must be in [1, 25]: 0");
        assertThatIllegalArgumentException().isThrownBy(() -> LspCompletionItem.builder("a").kind(26))
                .withMessage("kind must be in [1, 25]: 26");
        assertThatIllegalArgumentException().isThrownBy(() -> LspCompletionItem.builder("a").tags(List.of(2)))
                .withMessage("tag must be 1: 2");
        assertThatThrownBy(() -> LspCompletionItem.CODEC.decode(Json.parse("{\"label\":\"a\",\"kind\":26}")))
                .isInstanceOf(JsonDecodeException.class).hasMessageContaining("/kind");
        assertThatThrownBy(() -> LspCompletionItem.CODEC.decode(
                Json.parse("{\"label\":\"a\",\"textEdit\":{\"newText\":\"\",\"insert\":{}}}")))
                .isInstanceOf(JsonDecodeException.class).hasMessageContaining("/textEdit/replace");
    }

    @Test
    @DisplayName("the request keeps an unknown trigger kind and refuses a context without a kind")
    void decodesContext() {
        final String start = "{\"textDocument\":{\"uri\":\"file:///a\"},\"position\":{\"line\":0,\"character\":1}";

        assertThat(LspCompletionParams.CODEC.decode(Json.parse(start + ",\"context\":{\"triggerKind\":9}}"))
                .triggerKind()).isEqualTo(9);
        assertThatThrownBy(() -> LspCompletionParams.CODEC.decode(Json.parse(start + ",\"context\":{}}")))
                .isInstanceOf(JsonDecodeException.class).hasMessageContaining("/context/triggerKind");
        assertThatIllegalArgumentException().isThrownBy(() -> new LspCompletionParams(
                new LspTextDocumentIdentifier("file:///a"), new LspPosition(0, 0), null, "."))
                .withMessage("a trigger character needs a trigger kind");
    }

    @Test
    @DisplayName("descriptions leave out documentation, edits and data")
    void describesWithoutUserText() {
        final LspCompletionItem item = LspCompletionItem.builder("key").kind(10).detail("hidden")
                .documentation(LspMarkupContent.plainText("hidden"))
                .textEdit(new LspTextEdit(REPLACE, "hidden"))
                .data(JsonObject.builder().put("hidden", 1).build())
                .build();

        assertThat(item).hasToString("LspCompletionItem[label=\"key\", kind=10]");
        assertThat(new LspCompletionList(true, List.of(item)))
                .hasToString("LspCompletionList[isIncomplete=true, items=1]");
    }

    /**
     * Returns the completion coverage table.
     *
     * @return immutable conformance cases
     */
    @NotNull
    public static List<ConformanceCase<?>> cases() {
        final LspCompletionItem minimal = LspCompletionItem.builder("").build();
        final LspCompletionItem full = LspCompletionItem.builder("label")
                .kind(25)
                .tags(List.of(LspCompletionItem.TAG_DEPRECATED))
                .detail("detail")
                .documentation(LspMarkupContent.markdown("**text**"))
                .deprecated(true)
                .preselect(true)
                .sortText("00000")
                .filterText("filter")
                .snippet(true)
                .asIs(true)
                .textEdit(new LspTextEdit(REPLACE, "text"), INSERT)
                .additionalTextEdits(List.of(new LspTextEdit(ELSEWHERE, "use\n")))
                .data(JsonObject.builder().put("id", 1).build())
                .build();
        final String basis = "outside the represented completion basis";
        final String progress = "progress tokens are outside the protocol basis";
        return List.of(
                new ConformanceCase<>(LspCompletionParams.class, "CompletionParams", "CompletionParams",
                        LspCompletionParams.CODEC,
                        new LspCompletionParams(new LspTextDocumentIdentifier("file:///full.lang"),
                                new LspPosition(1, 2), 2, "."),
                        new LspCompletionParams(new LspTextDocumentIdentifier(""), new LspPosition(0, 0), null, null),
                        Map.of("workDoneToken", progress, "partialResultToken", progress), Set.of()),
                new ConformanceCase<>(LspCompletionItem.class, "CompletionItem", "CompletionItem",
                        LspCompletionItem.CODEC, full, minimal,
                        Map.of("labelDetails", basis, "insertText", "every item carries an edit",
                                "textEditText", basis,
                                "commitCharacters", basis, "command", basis),
                        Set.of()),
                new ConformanceCase<>(LspCompletionList.class, "CompletionList", "CompletionList",
                        LspCompletionList.CODEC,
                        new LspCompletionList(true, List.of(full, minimal)), new LspCompletionList(false, List.of()),
                        Map.of("itemDefaults", basis, "applyKind", basis), Set.of()));
    }
}
