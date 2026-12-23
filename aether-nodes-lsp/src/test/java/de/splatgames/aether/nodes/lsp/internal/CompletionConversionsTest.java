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
package de.splatgames.aether.nodes.lsp.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.nodes.ide.completion.CompletionKind;
import de.splatgames.aether.nodes.ide.completion.CompletionList;
import de.splatgames.aether.nodes.ide.completion.CompletionTrigger;
import de.splatgames.aether.nodes.ide.navigation.Markup;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.lsp.ClientCapabilities;
import de.splatgames.aether.nodes.lsp.convert.PositionConverter;
import de.splatgames.aether.nodes.lsp.protocol.LspPosition;
import de.splatgames.aether.nodes.lsp.protocol.LspRange;
import de.splatgames.aether.nodes.lsp.protocol.completion.LspCompletionItem;
import de.splatgames.aether.nodes.lsp.protocol.completion.LspCompletionList;
import de.splatgames.aether.nodes.lsp.protocol.completion.LspCompletionParams;
import de.splatgames.aether.nodes.lsp.protocol.document.LspTextDocumentIdentifier;
import de.splatgames.aether.nodes.lsp.protocol.formatting.LspTextEdit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests the conversion of completion lists for clients with different capabilities.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class CompletionConversionsTest {

    /**
     * Document URI of every converted list.
     */
    private static final String URI = "file:///a%20b.tiny";

    @Test
    @DisplayName("the order of the provider becomes the sort text, with one width for the whole list")
    void keepsOrder() {
        final LspCompletionList few = convert("{}", "", 0, CompletionList.of(TextRange.of(0, 0),
                List.of(item("b"), item("a"))));
        assertThat(few.items()).extracting(LspCompletionItem::label).containsExactly("b", "a");
        assertThat(few.items()).extracting(LspCompletionItem::sortText).containsExactly("00000", "00001");

        final List<LspCompletionItem> many = convert("{}", "", 0, CompletionList.of(TextRange.of(0, 0),
                Collections.nCopies(100_001, item("a")))).items();
        assertThat(many.getFirst().sortText()).isEqualTo("000000");
        assertThat(many.getLast().sortText()).isEqualTo("100000");
        assertThat(many).extracting(LspCompletionItem::sortText).isSorted();
    }

    @ParameterizedTest
    @EnumSource(CompletionKind.class)
    @DisplayName("the first eighteen kinds are always sent, later ones only when the client lists them")
    void gatesKinds(@NotNull final CompletionKind kind) {
        final CompletionItem item = CompletionItem.of("a", kind);
        final Integer number = kind.ordinal() + 1;

        assertThat(only("{}", item).kind()).isEqualTo(number <= 18 ? number : null);
        assertThat(only(completion("\"completionItemKind\":{\"valueSet\":[" + number + "]}"), item).kind())
                .isEqualTo(number);
        assertThat(only(completion("\"completionItemKind\":{\"valueSet\":[1,99,\"x\"]}"), item).kind())
                .isEqualTo(number <= 18 ? number : null);
    }

    @Test
    @DisplayName("deprecation is a tag, else the older flag, else nothing")
    void gatesDeprecation() {
        final CompletionItem item = item("a").withDeprecated(true);

        final LspCompletionItem tagged =
                only(option("\"tagSupport\":{\"valueSet\":[1]},\"deprecatedSupport\":true"), item);
        assertThat(tagged.tags()).containsExactly(1);
        assertThat(tagged.deprecated()).isFalse();
        final LspCompletionItem flagged = only(option("\"deprecatedSupport\":true"), item);
        assertThat(flagged.tags()).isEmpty();
        assertThat(flagged.deprecated()).isTrue();
        final LspCompletionItem plain = only("{}", item);
        assertThat(plain.tags()).isEmpty();
        assertThat(plain.deprecated()).isFalse();
        final LspCompletionItem current =
                only(option("\"tagSupport\":{\"valueSet\":[1]},\"deprecatedSupport\":true"), item("a"));
        assertThat(current.tags()).isEmpty();
        assertThat(current.deprecated()).isFalse();
    }

    @Test
    @DisplayName("preselection and Markdown need the capability of the client")
    void gatesPreselectionAndMarkdown() {
        final CompletionItem item = item("a").withPreselected(true).withDocumentation(Markup.markdown("**x**"));

        final LspCompletionItem rich = only(
                option("\"preselectSupport\":true,\"documentationFormat\":[\"markdown\"]"), item);
        assertThat(rich.preselect()).isTrue();
        assertThat(rich.documentation().kind()).isEqualTo("markdown");
        final LspCompletionItem plain = only(option("\"documentationFormat\":[\"plaintext\"]"), item);
        assertThat(plain.preselect()).isFalse();
        assertThat(plain.documentation().kind()).isEqualTo("plaintext");
        assertThat(plain.documentation().value()).isEqualTo("**x**");
        assertThat(only(option("\"preselectSupport\":true"), item("a")).preselect()).isFalse();
    }

    @Test
    @DisplayName("filter text is sent only when it differs from the label")
    void leavesOutRedundantFilterText() {
        assertThat(only("{}", item("a")).filterText()).isNull();
        assertThat(only("{}", item("a").withFilterText("a")).filterText()).isNull();
        assertThat(only("{}", item("a").withFilterText("b")).filterText()).isEqualTo("b");
    }

    @Test
    @DisplayName("an insert range is sent when the client knows it and text follows the caret")
    void splitsEdits() {
        final String support = option("\"insertReplaceSupport\":true");
        final CompletionList inside = CompletionList.of(TextRange.of(1, 4), List.of(item("x"),
                item("y").withEdit(new TextReplacement(TextRange.of(0, 5), "Y")),
                item("z").withEdit(new TextReplacement(TextRange.of(2, 2), "Z"))));

        final List<LspCompletionItem> split = convert(support, "abcdef", 2, inside).items();
        assertThat(split).extracting(item -> item.textEdit().range().start().character()).containsExactly(1, 0, 2);
        assertThat(split).extracting(item -> item.textEdit().range().end().character()).containsExactly(4, 5, 2);
        assertThat(split).extracting(item -> item.textEdit().newText()).containsExactly("x", "Y", "Z");
        assertThat(split.get(0).insertRange().start().character()).isEqualTo(1);
        assertThat(split.get(0).insertRange().end().character()).isEqualTo(2);
        assertThat(split.get(1).insertRange().start().character()).isZero();
        assertThat(split.get(1).insertRange().end().character()).isEqualTo(2);
        assertThat(split.get(2).insertRange()).isNull();
        assertThat(convert("{}", "abcdef", 2, inside).items()).extracting(LspCompletionItem::insertRange)
                .containsOnlyNulls();
        assertThat(convert(support, "abcdef", 4, CompletionList.of(TextRange.of(1, 4), List.of(item("x"))))
                .items().getFirst().insertRange()).isNull();
    }

    @Test
    @DisplayName("additional edits keep their order and get positions of the document")
    void convertsAdditionalEdits() {
        final CompletionItem item = item("x").withAdditionalEdits(List.of(
                new TextReplacement(TextRange.of(5, 6), ""), new TextReplacement(TextRange.of(0, 0), "use\n")));

        assertThat(convert("{}", "ab\ncd e", 4, CompletionList.of(TextRange.of(3, 5), List.of(item)))
                .items().getFirst().additionalTextEdits()).containsExactly(
                        new LspTextEdit(new LspRange(new LspPosition(0, 0), new LspPosition(0, 0)), "use\n"),
                        new LspTextEdit(new LspRange(new LspPosition(1, 2), new LspPosition(1, 3)), ""));
        assertThat(only("{}", item("a")).additionalTextEdits()).isEmpty();
    }

    @Test
    @DisplayName("an edit supplied on resolve lies before the word, also across lines, and a missing range is skipped")
    void comparesResolvedEditsWithRange() {
        final PositionConverter positions = positions("ab\ncd\nef");
        final LspRange word = new LspRange(new LspPosition(1, 0), new LspPosition(1, 2));
        final LspRange nothing = new LspRange(word.start(), word.start());

        for (final TextRange before : List.of(TextRange.of(0, 3), TextRange.empty(2), TextRange.empty(3))) {
            assertThat(CompletionConversions.resolvedEdits(
                    List.of(new TextReplacement(before, "e")), word, positions)).hasSize(1);
        }
        for (final TextRange behind : List.of(TextRange.of(0, 4), TextRange.of(4, 8), TextRange.of(0, 8),
                TextRange.empty(4), TextRange.empty(5), TextRange.of(5, 8), TextRange.empty(6))) {
            assertNotBefore(behind, word, positions);
        }
        assertThat(CompletionConversions.resolvedEdits(
                List.of(new TextReplacement(TextRange.of(0, 3), "e")), nothing, positions)).hasSize(1);
        assertNotBefore(TextRange.empty(3), nothing, positions);
    }

    /**
     * Requires an edit to be refused on resolve, and to be accepted when the range of the item is not known.
     *
     * @param place range of the edit
     * @param replaced range the item replaces
     * @param positions positions of the document
     */
    private static void assertNotBefore(@NotNull final TextRange place, @NotNull final LspRange replaced,
                                        @NotNull final PositionConverter positions) {
        final List<TextReplacement> edits = List.of(new TextReplacement(place, "e"));
        assertThatThrownBy(() -> CompletionConversions.resolvedEdits(edits, replaced, positions))
                .as(place.toString()).isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("an edit supplied on resolve does not lie before the range the item replaces");
        assertThat(CompletionConversions.resolvedEdits(edits, null, positions)).hasSize(1);
    }

    @ParameterizedTest
    @CsvSource(delimiter = ';', textBlock = """
            max();       4; max(${0})
            max();       0; ${0}max()
            a1;          1; a${0}1
            f($x, {y});  2; f(${0}\\$x, {y\\})
            a\\b$;        1; a${0}\\\\b\\$
            ${0};        2; \\${${0}0\\}
            😀();        3; 😀(${0})
            """)
    @DisplayName("a caret makes the text a snippet in which everything else is literal")
    void placesCaret(@NotNull final String text, final int caret, @NotNull final String snippet) {
        final CompletionItem item = item("a").withInsertText(text).withCaret(caret);

        final LspCompletionItem rich = only(option("\"snippetSupport\":true"), item);
        assertThat(rich.snippet()).isTrue();
        assertThat(rich.textEdit().newText()).isEqualTo(snippet);
        final LspCompletionItem plain = only("{}", item);
        assertThat(plain.snippet()).isFalse();
        assertThat(plain.textEdit().newText()).isEqualTo(text);
    }

    @Test
    @DisplayName("an item without a caret of its own stays plain text for every client")
    void keepsPlainText() {
        final CompletionItem item = item("a").withInsertText("${1:x}\\");
        for (final CompletionItem value : List.of(item, item.withCaret(7))) {
            final LspCompletionItem result = only(option("\"snippetSupport\":true"), value);

            assertThat(result.snippet()).isFalse();
            assertThat(result.textEdit().newText()).isEqualTo("${1:x}\\");
        }
    }

    @Test
    @DisplayName("data is wrapped with its document, and only that shape is unwrapped")
    void wrapsData() {
        final LspCompletionItem item = only("{}", item("a").withData("id-1"));
        assertThat(Json.write(item.data()))
                .isEqualTo("{\"an\":1,\"uri\":\"file:///a%20b.tiny\",\"data\":\"id-1\"}");
        assertThat(only("{}", item("a")).data()).isNull();
        assertThat(own(Json.write(item.data())))
                .isEqualTo(new CompletionConversions.OwnData("file:///a%20b.tiny", "id-1", false));
        final LspCompletionItem lazy = only("{}", item("a").withData("id-1").withLazyEdits(true));
        assertThat(Json.write(lazy.data()))
                .isEqualTo("{\"an\":1,\"uri\":\"file:///a%20b.tiny\",\"data\":\"id-1\",\"edits\":true}");
        assertThat(own(Json.write(lazy.data())).lazyEdits()).isTrue();
        assertThat(own("{\"an\":1,\"uri\":\"file:///a\",\"data\":\"x\",\"edits\":\"true\"}").lazyEdits()).isFalse();

        assertThat(CompletionConversions.ownData(JsonObject.empty())).isNull();
        assertThat(own("null")).isNull();
        assertThat(own("7")).isNull();
        assertThat(own("{\"an\":2,\"uri\":\"file:///a\",\"data\":\"x\"}")).isNull();
        assertThat(own("{\"an\":\"1\",\"uri\":\"file:///a\",\"data\":\"x\"}")).isNull();
        assertThat(own("{\"uri\":\"file:///a\",\"data\":\"x\"}")).isNull();
        assertThat(own("{\"an\":1,\"data\":\"x\"}")).isNull();
        assertThat(own("{\"an\":1,\"uri\":\"file:///a\",\"data\":{}}")).isNull();
        assertThat(own("{\"an\":1,\"uri\":\"file:///a\",\"data\":\"" + "x".repeat(4_096) + "\"}")).isNotNull();
        assertThat(own("{\"an\":1,\"uri\":\"file:///a\",\"data\":\"" + "x".repeat(4_097) + "\"}")).isNull();
    }

    @Test
    @DisplayName("every incomplete or unknown context counts as an invocation")
    void readsTriggers() {
        assertThat(trigger(null, null)).isEqualTo(CompletionTrigger.invoked());
        assertThat(trigger(1, null)).isEqualTo(CompletionTrigger.invoked());
        assertThat(trigger(1, ".")).isEqualTo(CompletionTrigger.invoked());
        assertThat(trigger(2, ".")).isEqualTo(CompletionTrigger.character('.'));
        assertThat(trigger(2, null)).isEqualTo(CompletionTrigger.invoked());
        assertThat(trigger(2, "")).isEqualTo(CompletionTrigger.invoked());
        assertThat(trigger(2, "::")).isEqualTo(CompletionTrigger.invoked());
        assertThat(trigger(2, "😀")).isEqualTo(CompletionTrigger.invoked());
        assertThat(trigger(3, null)).isEqualTo(CompletionTrigger.incomplete());
        assertThat(trigger(4, ".")).isEqualTo(CompletionTrigger.invoked());
        assertThat(trigger(-1, null)).isEqualTo(CompletionTrigger.invoked());
    }

    @Test
    @DisplayName("the conversion ends when the request is cancelled")
    void observesCancellation() {
        try (CancellationSource source = CancellationSource.create()) {
            source.cancel();
            assertThatThrownBy(() -> new CompletionConversions(ClientCapabilities.empty()).list(
                    CompletionList.of(TextRange.of(0, 0), List.of(item("a"))), 0, URI, positions(""), source.token()))
                    .isInstanceOf(CancelledException.class);
        }
    }

    /**
     * Creates a keyword item.
     *
     * @param label label of the item
     * @return the item
     */
    @NotNull
    private static CompletionItem item(@NotNull final String label) {
        return CompletionItem.of(label, CompletionKind.KEYWORD);
    }

    /**
     * Wraps members in the completion capability of a client.
     *
     * @param members JSON members
     * @return client capabilities as JSON text
     */
    @NotNull
    private static String completion(@NotNull final String members) {
        return "{\"textDocument\":{\"completion\":{" + members + "}}}";
    }

    /**
     * Wraps members in the completion item capability of a client.
     *
     * @param members JSON members
     * @return client capabilities as JSON text
     */
    @NotNull
    private static String option(@NotNull final String members) {
        return completion("\"completionItem\":{" + members + '}');
    }

    /**
     * Converts a list.
     *
     * @param client client capabilities as JSON text
     * @param text document text
     * @param offset caret offset
     * @param list source list
     * @return the protocol list
     */
    @NotNull
    private static LspCompletionList convert(@NotNull final String client, @NotNull final String text,
                                             final int offset, @NotNull final CompletionList list) {
        return new CompletionConversions(ClientCapabilities.of((JsonObject) Json.parse(client)))
                .list(list, offset, URI, positions(text), Cancellation.none());
    }

    /**
     * Converts one item in an empty document.
     *
     * @param client client capabilities as JSON text
     * @param item source item
     * @return the protocol item
     */
    @NotNull
    private static LspCompletionItem only(@NotNull final String client, @NotNull final CompletionItem item) {
        return convert(client, "", 0, CompletionList.of(TextRange.of(0, 0), List.of(item))).items().getFirst();
    }

    /**
     * Unwraps the data of an item.
     *
     * @param data data as JSON text
     * @return the unwrapped data, or {@code null}
     */
    @Nullable
    private static CompletionConversions.OwnData own(@NotNull final String data) {
        return CompletionConversions.ownData(JsonObject.builder()
                .put("label", "a").put("data", Json.parse(data)).build());
    }

    /**
     * Reads the trigger of a request.
     *
     * @param kind trigger kind, or {@code null}
     * @param character trigger character, or {@code null}
     * @return the trigger
     */
    @NotNull
    private static CompletionTrigger trigger(@Nullable final Integer kind, @Nullable final String character) {
        return CompletionConversions.trigger(new LspCompletionParams(
                new LspTextDocumentIdentifier(URI), new LspPosition(0, 0), kind, character));
    }

    /**
     * Creates a position converter.
     *
     * @param text document text
     * @return the converter
     */
    @NotNull
    private static PositionConverter positions(@NotNull final String text) {
        return PositionConverter.of(SourceText.of("a.tiny", text));
    }
}
