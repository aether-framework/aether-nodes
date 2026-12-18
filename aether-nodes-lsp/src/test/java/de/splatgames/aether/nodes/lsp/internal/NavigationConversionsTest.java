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

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.format.FormattingOptions;
import de.splatgames.aether.nodes.ide.navigation.DocumentHighlight;
import de.splatgames.aether.nodes.ide.navigation.DocumentHighlightKind;
import de.splatgames.aether.nodes.ide.navigation.Hover;
import de.splatgames.aether.nodes.ide.navigation.Markup;
import de.splatgames.aether.nodes.ide.navigation.NavigationTarget;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.ClientCapabilities;
import de.splatgames.aether.nodes.lsp.convert.PositionConverter;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspDocumentHighlight;
import de.splatgames.aether.nodes.lsp.protocol.formatting.LspFormattingOptions;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspHover;
import de.splatgames.aether.nodes.lsp.protocol.LspLocation;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspLocationLink;
import de.splatgames.aether.nodes.lsp.protocol.formatting.LspTextEdit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies hover, navigation and formatting protocol conversions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NavigationConversionsTest {

    /**
     * First host-local fixture file.
     */
    @NotNull
    private static final FileId FILE_A = new FileId(0);

    /**
     * Second host-local fixture file.
     */
    @NotNull
    private static final FileId FILE_B = new FileId(1);

    @Test
    @DisplayName("hover conversion capability-gates Markdown without changing its text")
    void hoverFormats() {
        final Hover markdown = new Hover(TextRange.of(0, 4), Markup.markdown("**x**"));
        final Hover plain = new Hover(TextRange.of(0, 4), Markup.plaintext("x"));
        final ClientCapabilities markdownClient = capabilities(
                "{\"textDocument\":{\"hover\":{\"contentFormat\":[\"markdown\"]}}}");
        final ClientCapabilities plainClient = capabilities(
                "{\"textDocument\":{\"hover\":{\"contentFormat\":[\"plaintext\"]}}}");

        assertAll(
                () -> assertThat(hoverJson(NavigationConversions.hover(
                                markdown, positions("word"), markdownClient)))
                        .isEqualTo("{\"contents\":{\"kind\":\"markdown\",\"value\":\"**x**\"},"
                                + "\"range\":{\"start\":{\"line\":0,\"character\":0},\"end\":{"
                                + "\"line\":0,\"character\":4}}}"),
                () -> assertThat(NavigationConversions.hover(
                                markdown, positions("word"), ClientCapabilities.empty()).contents().kind())
                        .isEqualTo("plaintext"),
                () -> assertThat(NavigationConversions.hover(
                                markdown, positions("word"), plainClient).contents().kind())
                        .isEqualTo("plaintext"),
                () -> assertThat(NavigationConversions.hover(
                                plain, positions("word"), markdownClient).contents().kind())
                        .isEqualTo("plaintext"));
    }

    @Test
    @DisplayName("locations preserve input order and omit files without snapshot text")
    void locations() {
        final List<FileRange> ranges = List.of(
                new FileRange(FILE_A, TextRange.of(0, 2)),
                new FileRange(FILE_B, TextRange.of(3, 4)));
        final PositionConverter first = positions("ab cd");
        final PositionConverter second = positions("x\ny z");
        final List<LspLocation> both = NavigationConversions.locations(
                ranges,
                file -> file.equals(FILE_A) ? "file:///a" : "file:///b",
                file -> file.equals(FILE_A) ? first : second,
                Cancellation.NONE);
        final List<LspLocation> one = NavigationConversions.locations(
                ranges,
                file -> file.equals(FILE_A) ? "file:///a" : "file:///b",
                file -> file.equals(FILE_A) ? first : null,
                Cancellation.NONE);

        assertAll(
                () -> assertThat(locationJson(both)).isEqualTo("[{\"uri\":\"file:///a\",\"range\":{"
                        + "\"start\":{\"line\":0,\"character\":0},\"end\":{\"line\":0,\"character\":2}}},"
                        + "{\"uri\":\"file:///b\",\"range\":{\"start\":{\"line\":1,\"character\":1},"
                        + "\"end\":{\"line\":1,\"character\":2}}}]"),
                () -> assertThat(one).hasSize(1),
                () -> assertThatNullPointerException().isThrownBy(() -> NavigationConversions.locations(
                                ranges, ignored -> null, ignored -> first, Cancellation.NONE))
                        .withMessage("uris returned null for file 0"));
    }

    @Test
    @DisplayName("definitions use full and focus ranges for links and only focus ranges for locations")
    void definitions() {
        final NavigationTarget target = new NavigationTarget(
                FILE_B, TextRange.of(2, 5), TextRange.of(2, 3));
        final PositionConverter targetPositions = positions("x\ny z");
        final List<LspLocationLink> links = NavigationConversions.definitionLinks(
                List.of(target), ignored -> "file:///b", ignored -> targetPositions, Cancellation.NONE);
        final List<LspLocation> locations = NavigationConversions.definitionLocations(
                List.of(target), ignored -> "file:///b", ignored -> targetPositions, Cancellation.NONE);
        final List<LspLocationLink> unavailable = NavigationConversions.definitionLinks(
                List.of(target), ignored -> "file:///b", ignored -> null, Cancellation.NONE);

        assertAll(
                () -> assertThat(locationLinkJson(links)).isEqualTo("[{\"targetUri\":\"file:///b\","
                        + "\"targetRange\":{\"start\":{\"line\":1,\"character\":0},\"end\":{"
                        + "\"line\":1,\"character\":3}},\"targetSelectionRange\":{\"start\":{\"line\":1,"
                        + "\"character\":0},\"end\":{\"line\":1,\"character\":1}}}]"),
                () -> assertThat(locationJson(locations)).isEqualTo("[{\"uri\":\"file:///b\",\"range\":{"
                        + "\"start\":{\"line\":1,\"character\":0},\"end\":{\"line\":1,\"character\":1}}}]"),
                () -> assertThat(unavailable).isEmpty(),
                () -> assertThat(NavigationConversions.definitionLinks(
                        List.of(), ignored -> "file:///b", ignored -> targetPositions, Cancellation.NONE)).isEmpty(),
                () -> assertThat(NavigationConversions.definitionLocations(
                        List.of(), ignored -> "file:///b", ignored -> targetPositions, Cancellation.NONE)).isEmpty());
    }

    @Test
    @DisplayName("text edits use original-text positions and keep replacement order")
    void textEdits() {
        final List<TextReplacement> replacements = List.of(
                new TextReplacement(TextRange.of(0, 5), "a b\n"),
                new TextReplacement(TextRange.of(6, 7), "d"));
        final List<LspTextEdit> edits = NavigationConversions.textEdits(
                replacements, positions("a  b\nc\n"), Cancellation.NONE);

        assertThat(editJson(edits)).isEqualTo("[{\"range\":{\"start\":{\"line\":0,\"character\":0},"
                + "\"end\":{\"line\":1,\"character\":0}},\"newText\":\"a b\\n\"},{\"range\":{"
                + "\"start\":{\"line\":1,\"character\":1},\"end\":{\"line\":2,\"character\":0}},"
                + "\"newText\":\"d\"}]");
    }

    @Test
    @DisplayName("document highlights convert UTF-16 ranges and always carry an explicit kind")
    void documentHighlights() {
        final List<DocumentHighlight> highlights = List.of(
                DocumentHighlight.text(TextRange.of(0, 2)),
                new DocumentHighlight(TextRange.of(3, 5), DocumentHighlightKind.READ),
                new DocumentHighlight(TextRange.of(6, 8), DocumentHighlightKind.WRITE));
        final List<LspDocumentHighlight> converted = NavigationConversions.documentHighlights(
                highlights, positions("\uD801\uDC00 \uD801\uDC00\n\uD801\uDC00"), Cancellation.NONE);

        assertThat(Json.write(JsonCodecs.listOf(LspDocumentHighlight.CODEC).encode(converted))).isEqualTo(
                "[{\"range\":{\"start\":{\"line\":0,\"character\":0},\"end\":{\"line\":0,\"character\":2}},"
                        + "\"kind\":1},{\"range\":{\"start\":{\"line\":0,\"character\":3},\"end\":{\"line\":0,"
                        + "\"character\":5}},\"kind\":2},{\"range\":{\"start\":{\"line\":1,\"character\":0},"
                        + "\"end\":{\"line\":1,\"character\":2}},\"kind\":3}]");
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> NavigationConversions.documentHighlights(
                                null, positions("x"), Cancellation.NONE))
                        .withMessage("highlights"),
                () -> assertThatNullPointerException().isThrownBy(() -> NavigationConversions.documentHighlights(
                                highlights, null, Cancellation.NONE))
                        .withMessage("positions"),
                () -> assertThatNullPointerException().isThrownBy(() -> NavigationConversions.documentHighlights(
                                highlights, positions("x"), null))
                        .withMessage("cancellation"),
                () -> assertThatNullPointerException().isThrownBy(() -> NavigationConversions.documentHighlights(
                                Collections.singletonList(null), positions("x"), Cancellation.NONE))
                        .withMessage("highlights[0]"));
        try (CancellationSource source = CancellationSource.create()) {
            source.cancel();
            assertThatThrownBy(() -> NavigationConversions.documentHighlights(
                    highlights, positions("\uD801\uDC00 \uD801\uDC00\n\uD801\uDC00"), source.token()))
                    .isInstanceOf(CancelledException.class);
        }
    }

    @Test
    @DisplayName("location conversion observes cancellation after the first interval")
    void cancelsDuringLocationConversion() {
        final FileRange range = new FileRange(FILE_A, TextRange.of(0, 1));
        final PositionConverter positions = positions("x");
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> polls.incrementAndGet() >= 2;

        assertThatThrownBy(() -> NavigationConversions.locations(
                        Collections.nCopies(1_025, range), ignored -> "file:///a", ignored -> positions,
                        cancellation))
                .isInstanceOf(CancelledException.class);
        assertThat(polls).hasValue(2);
    }

    @Test
    @DisplayName("formatting options clamp tab size, default nullable flags and ignore custom properties")
    void formattingOptions() {
        final FormattingOptions low = NavigationConversions.formattingOptions(
                new LspFormattingOptions(0, true, null, null, null, JsonObject.empty()));
        final FormattingOptions high = NavigationConversions.formattingOptions(
                new LspFormattingOptions(1_000, false, true, true, true,
                        JsonObject.builder().put("x", 1).build()));
        final FormattingOptions defaults = NavigationConversions.formattingOptions(
                new LspFormattingOptions(4, true, false, null, null, JsonObject.empty()));

        assertAll(
                () -> assertThat(low).isEqualTo(FormattingOptions.of(1, true)),
                () -> assertThat(high.tabSize()).isEqualTo(64),
                () -> assertThat(high.insertSpaces()).isFalse(),
                () -> assertThat(high.trimTrailingWhitespace()).isTrue(),
                () -> assertThat(high.insertFinalNewline()).isTrue(),
                () -> assertThat(high.trimFinalNewlines()).isTrue(),
                () -> assertThat(defaults).isEqualTo(FormattingOptions.defaults()));
    }

    @Test
    @DisplayName("navigation conversions reject null arguments and observe pre-cancellation")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullsAndObservesCancellation() {
        final PositionConverter positions = positions("word");
        final Hover hover = new Hover(TextRange.of(0, 4), Markup.plaintext("word"));
        final FileRange range = new FileRange(FILE_A, TextRange.of(0, 1));
        final NavigationTarget target = new NavigationTarget(
                FILE_A, TextRange.of(0, 2), TextRange.of(0, 1));
        final TextReplacement replacement = new TextReplacement(TextRange.of(0, 1), "x");

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> NavigationConversions.hover(
                                null, positions, ClientCapabilities.empty()))
                        .withMessage("hover"),
                () -> assertThatNullPointerException().isThrownBy(() -> NavigationConversions.hover(
                                hover, null, ClientCapabilities.empty()))
                        .withMessage("positions"),
                () -> assertThatNullPointerException().isThrownBy(() -> NavigationConversions.hover(
                                hover, positions, null))
                        .withMessage("client"),
                () -> assertThatNullPointerException().isThrownBy(() -> NavigationConversions.locations(
                                null, ignored -> "file:///a", ignored -> positions, Cancellation.NONE))
                        .withMessage("ranges"),
                () -> assertThatNullPointerException().isThrownBy(() -> NavigationConversions.locations(
                                List.of(range), null, ignored -> positions, Cancellation.NONE))
                        .withMessage("uris"),
                () -> assertThatNullPointerException().isThrownBy(() -> NavigationConversions.locations(
                                List.of(range), ignored -> "file:///a", null, Cancellation.NONE))
                        .withMessage("positions"),
                () -> assertThatNullPointerException().isThrownBy(() -> NavigationConversions.locations(
                                List.of(range), ignored -> "file:///a", ignored -> positions, null))
                        .withMessage("cancellation"),
                () -> assertThatNullPointerException().isThrownBy(() -> NavigationConversions.locations(
                                Collections.singletonList(null), ignored -> "file:///a", ignored -> positions,
                                Cancellation.NONE))
                        .withMessage("ranges[0]"),
                () -> assertThatNullPointerException().isThrownBy(() -> NavigationConversions.definitionLocations(
                                null, ignored -> "file:///a", ignored -> positions, Cancellation.NONE))
                        .withMessage("targets"),
                () -> assertThatNullPointerException().isThrownBy(() -> NavigationConversions.definitionLocations(
                                List.of(target), null, ignored -> positions, Cancellation.NONE))
                        .withMessage("uris"),
                () -> assertThatNullPointerException().isThrownBy(() -> NavigationConversions.definitionLocations(
                                List.of(target), ignored -> "file:///a", null, Cancellation.NONE))
                        .withMessage("positions"),
                () -> assertThatNullPointerException().isThrownBy(() -> NavigationConversions.definitionLocations(
                                List.of(target), ignored -> "file:///a", ignored -> positions, null))
                        .withMessage("cancellation"),
                () -> assertThatNullPointerException().isThrownBy(() -> NavigationConversions.definitionLocations(
                                Collections.singletonList(null), ignored -> "file:///a", ignored -> positions,
                                Cancellation.NONE))
                        .withMessage("targets[0]"),
                () -> assertThatNullPointerException().isThrownBy(() -> NavigationConversions.definitionLinks(
                                null, ignored -> "file:///a", ignored -> positions, Cancellation.NONE))
                        .withMessage("targets"),
                () -> assertThatNullPointerException().isThrownBy(() -> NavigationConversions.definitionLinks(
                                List.of(target), null, ignored -> positions, Cancellation.NONE))
                        .withMessage("uris"),
                () -> assertThatNullPointerException().isThrownBy(() -> NavigationConversions.definitionLinks(
                                List.of(target), ignored -> "file:///a", null, Cancellation.NONE))
                        .withMessage("positions"),
                () -> assertThatNullPointerException().isThrownBy(() -> NavigationConversions.definitionLinks(
                                List.of(target), ignored -> "file:///a", ignored -> positions, null))
                        .withMessage("cancellation"),
                () -> assertThatNullPointerException().isThrownBy(() -> NavigationConversions.definitionLinks(
                                Collections.singletonList(null), ignored -> "file:///a", ignored -> positions,
                                Cancellation.NONE))
                        .withMessage("targets[0]"),
                () -> assertThatNullPointerException().isThrownBy(() -> NavigationConversions.textEdits(
                                null, positions, Cancellation.NONE))
                        .withMessage("replacements"),
                () -> assertThatNullPointerException().isThrownBy(() -> NavigationConversions.textEdits(
                                List.of(replacement), null, Cancellation.NONE))
                        .withMessage("positions"),
                () -> assertThatNullPointerException().isThrownBy(() -> NavigationConversions.textEdits(
                                List.of(replacement), positions, null))
                        .withMessage("cancellation"),
                () -> assertThatNullPointerException().isThrownBy(() -> NavigationConversions.textEdits(
                                Collections.singletonList(null), positions, Cancellation.NONE))
                        .withMessage("replacements[0]"),
                () -> assertThatNullPointerException().isThrownBy(() ->
                                NavigationConversions.formattingOptions(null))
                        .withMessage("options"));

        try (CancellationSource source = CancellationSource.create()) {
            source.cancel();
            assertAll(
                    () -> assertThatThrownBy(() -> NavigationConversions.locations(
                                    List.of(range), ignored -> "file:///a", ignored -> positions, source.token()))
                            .isInstanceOf(CancelledException.class),
                    () -> assertThatThrownBy(() -> NavigationConversions.definitionLocations(
                                    List.of(target), ignored -> "file:///a", ignored -> positions, source.token()))
                            .isInstanceOf(CancelledException.class),
                    () -> assertThatThrownBy(() -> NavigationConversions.definitionLinks(
                                    List.of(target), ignored -> "file:///a", ignored -> positions, source.token()))
                            .isInstanceOf(CancelledException.class),
                    () -> assertThatThrownBy(() -> NavigationConversions.textEdits(
                                    List.of(replacement), positions, source.token()))
                            .isInstanceOf(CancelledException.class));
        }
    }

    /**
     * Encodes one hover.
     *
     * @param hover protocol hover
     * @return compact JSON object
     */
    @NotNull
    private static String hoverJson(@NotNull final LspHover hover) {
        return Json.write(LspHover.CODEC.encode(hover));
    }

    /**
     * Encodes locations.
     *
     * @param locations protocol locations
     * @return compact JSON list
     */
    @NotNull
    private static String locationJson(@NotNull final List<LspLocation> locations) {
        return Json.write(JsonCodecs.listOf(LspLocation.CODEC).encode(locations));
    }

    /**
     * Encodes location links.
     *
     * @param links protocol location links
     * @return compact JSON list
     */
    @NotNull
    private static String locationLinkJson(@NotNull final List<LspLocationLink> links) {
        return Json.write(JsonCodecs.listOf(LspLocationLink.CODEC).encode(links));
    }

    /**
     * Encodes text edits.
     *
     * @param edits protocol edits
     * @return compact JSON list
     */
    @NotNull
    private static String editJson(@NotNull final List<LspTextEdit> edits) {
        return Json.write(JsonCodecs.listOf(LspTextEdit.CODEC).encode(edits));
    }

    /**
     * Creates a UTF-16 converter for one named test text.
     *
     * @param text source contents
     * @return fresh converter
     */
    @NotNull
    private static PositionConverter positions(@NotNull final String text) {
        return PositionConverter.of(SourceText.of("t", text));
    }

    /**
     * Parses one capability object.
     *
     * @param json object JSON text
     * @return immutable capability view
     */
    @NotNull
    private static ClientCapabilities capabilities(@NotNull final String json) {
        return ClientCapabilities.of(JsonFields.requireObject(Json.parse(json)));
    }
}
