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
import de.splatgames.aether.nodes.ide.VfsPath;
import de.splatgames.aether.nodes.ide.structure.DocumentLink;
import de.splatgames.aether.nodes.ide.structure.DocumentSymbol;
import de.splatgames.aether.nodes.ide.structure.FoldingKind;
import de.splatgames.aether.nodes.ide.structure.FoldingRange;
import de.splatgames.aether.nodes.ide.structure.SelectionChain;
import de.splatgames.aether.nodes.ide.structure.SymbolKind;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.codec.JsonCodecs;
import de.splatgames.aether.nodes.json.codec.JsonFields;
import de.splatgames.aether.nodes.lsp.ClientCapabilities;
import de.splatgames.aether.nodes.lsp.convert.PositionConverter;
import de.splatgames.aether.nodes.lsp.protocol.navigation.LspDocumentLink;
import de.splatgames.aether.nodes.lsp.protocol.symbol.LspDocumentSymbol;
import de.splatgames.aether.nodes.lsp.protocol.structure.LspFoldingRange;
import de.splatgames.aether.nodes.lsp.protocol.structure.LspSelectionRange;
import de.splatgames.aether.nodes.lsp.protocol.symbol.LspSymbolInformation;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies structure conversion bounds, capability gates and protocol coordinates.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StructureConversionsTest {

    /**
     * Client that accepts line-only folding ranges.
     */
    @NotNull
    private static final ClientCapabilities LINE_ONLY = capabilities(
            "{\"textDocument\":{\"foldingRange\":{\"lineFoldingOnly\":true}}}");

    /**
     * Client with no optional capabilities.
     */
    @NotNull
    private static final ClientCapabilities MINIMAL = ClientCapabilities.empty();

    @Test
    @DisplayName("line-folding clients exclude single lines and final lines with following content")
    void foldsForLineFoldingClients() {
        assertAll(
                () -> assertThat(foldJson("a {\n  b\n}\n", 2, 8, LINE_ONLY))
                        .isEqualTo("[{\"startLine\":0,\"endLine\":1}]"),
                () -> assertThat(foldJson("  a {\n    b\n  }\n", 4, 14, LINE_ONLY))
                        .isEqualTo("[{\"startLine\":0,\"endLine\":1}]"),
                () -> assertThat(foldJson("a { b }\n", 2, 6, LINE_ONLY)).isEqualTo("[]"),
                () -> assertThat(foldJson("/* a\r\n b */ x\r\ny", 0, 11, LINE_ONLY)).isEqualTo("[]"),
                () -> assertThat(foldJson("/* a\r\n b */  \r\ny", 0, 11, LINE_ONLY))
                        .isEqualTo("[{\"startLine\":0,\"endLine\":1}]"),
                () -> assertThat(foldJson("a\nb\nc", 0, 5, LINE_ONLY))
                        .isEqualTo("[{\"startLine\":0,\"endLine\":2}]"),
                () -> assertThat(foldJson("a\nb\nc", 0, 2, LINE_ONLY)).isEqualTo("[]"),
                () -> assertThat(foldJson("a\nb\nc", 0, 4, LINE_ONLY))
                        .isEqualTo("[{\"startLine\":0,\"endLine\":1}]"),
                () -> assertThat(foldJson("a\rb\rc", 0, 5, LINE_ONLY))
                        .isEqualTo("[{\"startLine\":0,\"endLine\":2}]"),
                () -> assertThat(foldJson("a\r\nb", 0, 2, LINE_ONLY)).isEqualTo("[]"),
                () -> assertThat(foldJson("a\r\nb", 0, 4, LINE_ONLY))
                        .isEqualTo("[{\"startLine\":0,\"endLine\":1}]"),
                () -> assertThat(foldJson("a\nb\n", 0, 4, LINE_ONLY))
                        .isEqualTo("[{\"startLine\":0,\"endLine\":1}]"));
    }

    @Test
    @DisplayName("character-folding clients receive exact UTF-16 endpoints")
    void foldsWithCharactersOtherwise() {
        assertAll(
                () -> assertThat(foldJson("a {\n  b\n}\n", 2, 8, MINIMAL)).isEqualTo(
                        "[{\"startLine\":0,\"startCharacter\":2,\"endLine\":1,\"endCharacter\":3}]"),
                () -> assertThat(foldJson("  a {\n    b\n  }\n", 4, 14, MINIMAL)).isEqualTo(
                        "[{\"startLine\":0,\"startCharacter\":4,\"endLine\":2,\"endCharacter\":2}]"),
                () -> assertThat(foldJson("a { b }\n", 2, 6, MINIMAL)).isEqualTo("[]"),
                () -> assertThat(foldJson("/* a\r\n b */ x\r\ny", 0, 11, MINIMAL)).isEqualTo(
                        "[{\"startLine\":0,\"startCharacter\":0,\"endLine\":1,\"endCharacter\":5}]"),
                () -> assertThat(foldJson("/* a\r\n b */  \r\ny", 0, 11, MINIMAL)).isEqualTo(
                        "[{\"startLine\":0,\"startCharacter\":0,\"endLine\":1,\"endCharacter\":5}]"),
                () -> assertThat(foldJson("a\nb\nc", 0, 5, MINIMAL)).isEqualTo(
                        "[{\"startLine\":0,\"startCharacter\":0,\"endLine\":2,\"endCharacter\":1}]"),
                () -> assertThat(foldJson("a\nb\nc", 0, 2, MINIMAL)).isEqualTo("[]"),
                () -> assertThat(foldJson("a\nb\nc", 0, 4, MINIMAL)).isEqualTo(
                        "[{\"startLine\":0,\"startCharacter\":0,\"endLine\":1,\"endCharacter\":1}]"),
                () -> assertThat(foldJson("a\rb\rc", 0, 5, MINIMAL)).isEqualTo(
                        "[{\"startLine\":0,\"startCharacter\":0,\"endLine\":2,\"endCharacter\":1}]"),
                () -> assertThat(foldJson("a\r\nb", 0, 2, MINIMAL)).isEqualTo("[]"),
                () -> assertThat(foldJson("a\r\nb", 0, 4, MINIMAL)).isEqualTo(
                        "[{\"startLine\":0,\"startCharacter\":0,\"endLine\":1,\"endCharacter\":1}]"),
                () -> assertThat(foldJson("a\nb\n", 0, 4, MINIMAL)).isEqualTo(
                        "[{\"startLine\":0,\"startCharacter\":0,\"endLine\":1,\"endCharacter\":1}]"));
    }

    @Test
    @DisplayName("line-only folds keep the longest range per start line while character folds keep both")
    void keepsOneFoldPerStartLine() {
        final List<FoldingRange> shiftedLongest = List.of(
                fold(0, 5, FoldingKind.OTHER, null),
                fold(1, 7, FoldingKind.OTHER, null));
        final List<FoldingRange> sameStart = List.of(
                fold(0, 7, FoldingKind.OTHER, null),
                fold(0, 4, FoldingKind.COMMENT, null));

        assertAll(
                () -> assertThat(foldJson("ab\nc\nd\ne\n", shiftedLongest, LINE_ONLY))
                        .isEqualTo("[{\"startLine\":0,\"endLine\":2}]"),
                () -> assertThat(foldJson("a\nb\nc\nd\n", sameStart, LINE_ONLY))
                        .isEqualTo("[{\"startLine\":0,\"endLine\":3}]"),
                () -> assertThat(foldJson("a\nb\nc\nd\n", sameStart, MINIMAL)).isEqualTo("["
                        + "{\"startLine\":0,\"startCharacter\":0,\"endLine\":3,\"endCharacter\":1},"
                        + "{\"startLine\":0,\"startCharacter\":0,\"endLine\":1,\"endCharacter\":1,"
                        + "\"kind\":\"comment\"}]")
        );
    }

    @Test
    @DisplayName("folding range limits keep the first normalized ranges and ignore malformed hints")
    void appliesRangeLimit() {
        final String text = "a\nb\nc\nd\ne\nf\n";
        final List<FoldingRange> ranges = List.of(
                fold(0, 3, FoldingKind.OTHER, null),
                fold(4, 7, FoldingKind.OTHER, null),
                fold(8, 11, FoldingKind.OTHER, null));
        final String all = "[{\"startLine\":0,\"endLine\":1},{\"startLine\":2,\"endLine\":3},"
                + "{\"startLine\":4,\"endLine\":5}]";

        assertAll(
                () -> assertThat(foldJson(text, ranges, foldingClient("2")))
                        .isEqualTo("[{\"startLine\":0,\"endLine\":1},{\"startLine\":2,\"endLine\":3}]"),
                () -> assertThat(foldJson(text, ranges, foldingClient("0"))).isEqualTo("[]"),
                () -> assertThat(foldJson(text, ranges, foldingClient("\"x\""))).isEqualTo(all),
                () -> assertThat(foldJson(text, ranges, foldingClient("-1"))).isEqualTo(all),
                () -> assertThat(foldJson(text, ranges, foldingClient("2.5"))).isEqualTo(all),
                () -> assertThat(foldJson(text, ranges, foldingClient("1e99"))).isEqualTo(all));
    }

    @Test
    @DisplayName("folding kinds and collapsed text obey their protocol gates")
    void gatesKindAndCollapsedText() {
        final String text = "a\nb\n";
        final ClientCapabilities collapsed = capabilities("{\"textDocument\":{\"foldingRange\":{"
                + "\"lineFoldingOnly\":true,\"foldingRange\":{\"collapsedText\":true}}}}");
        final ClientCapabilities customKinds = capabilities("{\"textDocument\":{\"foldingRange\":{"
                + "\"lineFoldingOnly\":true,\"foldingRangeKind\":{\"valueSet\":[\"custom\"]}}}}");

        assertAll(
                () -> assertThat(foldJson(text,
                                List.of(fold(0, 4, FoldingKind.REGION, "...")), LINE_ONLY))
                        .isEqualTo("[{\"startLine\":0,\"endLine\":1,\"kind\":\"region\"}]"),
                () -> assertThat(foldJson(text,
                                List.of(fold(0, 4, FoldingKind.REGION, "...")), collapsed))
                        .isEqualTo("[{\"startLine\":0,\"endLine\":1,\"kind\":\"region\","
                                + "\"collapsedText\":\"...\"}]"),
                () -> assertThat(foldJson(text,
                                List.of(fold(0, 4, FoldingKind.OTHER, "...")), collapsed))
                        .isEqualTo("[{\"startLine\":0,\"endLine\":1,\"collapsedText\":\"...\"}]"),
                () -> assertThat(foldJson(text,
                                List.of(fold(0, 4, FoldingKind.of("custom"), null)), collapsed))
                        .isEqualTo("[{\"startLine\":0,\"endLine\":1}]"),
                () -> assertThat(foldJson(text,
                                List.of(fold(0, 4, FoldingKind.of("custom"), null)), customKinds))
                        .isEqualTo("[{\"startLine\":0,\"endLine\":1,\"kind\":\"custom\"}]"));
    }

    @Test
    @DisplayName("hierarchical symbols preserve ranges, details, tags and client-supported kinds")
    void hierarchicalSymbols() {
        final PositionConverter positions = positions("ns {\n  k = 1\n}\n");
        final DocumentSymbol symbol = symbolTree();
        final ClientCapabilities allKinds = capabilities(
                "{\"textDocument\":{\"documentSymbol\":{\"symbolKind\":{\"valueSet\":[]}}}}");
        final String expected = "[{\"name\":\"ns\",\"kind\":3,\"range\":{\"start\":{\"line\":0,"
                + "\"character\":0},\"end\":{\"line\":2,\"character\":1}},\"selectionRange\":{"
                + "\"start\":{\"line\":0,\"character\":0},\"end\":{\"line\":0,\"character\":2}},"
                + "\"children\":[{\"name\":\"k\",\"detail\":\"1\",\"kind\":20,\"tags\":[1],"
                + "\"range\":{\"start\":{\"line\":1,\"character\":2},\"end\":{\"line\":1,"
                + "\"character\":7}},\"selectionRange\":{\"start\":{\"line\":1,\"character\":2},"
                + "\"end\":{\"line\":1,\"character\":3}}}]}]";

        assertAll(
                () -> assertThat(symbolJson(StructureConversions.hierarchicalSymbols(
                        List.of(symbol), positions, allKinds, Cancellation.NONE))).isEqualTo(expected),
                () -> assertThat(symbolJson(StructureConversions.hierarchicalSymbols(
                                List.of(symbol), positions, MINIMAL, Cancellation.NONE)))
                        .isEqualTo(expected.replace("\"kind\":20", "\"kind\":7")));
    }

    @Test
    @DisplayName("flat symbols preserve pre-order and gate tags and extended kinds")
    void flatSymbols() {
        final PositionConverter positions = positions("ns {\n  k = 1\n}\n");
        final DocumentSymbol symbol = symbolTree();
        final ClientCapabilities tagsAndKinds = capabilities("{\"textDocument\":{\"documentSymbol\":{"
                + "\"symbolKind\":{\"valueSet\":[]},\"tagSupport\":{\"valueSet\":[1]}}}}");
        final String oldClient = "[{\"name\":\"ns\",\"kind\":3,\"location\":{\"uri\":"
                + "\"file:///ws/a.tiny\",\"range\":{\"start\":{\"line\":0,\"character\":0},"
                + "\"end\":{\"line\":2,\"character\":1}}}},{\"name\":\"k\",\"kind\":7,"
                + "\"containerName\":\"ns\",\"deprecated\":true,\"location\":{\"uri\":"
                + "\"file:///ws/a.tiny\",\"range\":{\"start\":{\"line\":1,\"character\":2},"
                + "\"end\":{\"line\":1,\"character\":7}}}}]";
        final String newClient = oldClient.replace(
                "\"kind\":7,\"containerName\":\"ns\",\"deprecated\":true",
                "\"kind\":20,\"tags\":[1],\"containerName\":\"ns\"");

        assertAll(
                () -> assertThat(flatSymbolJson(StructureConversions.flatSymbols(
                                List.of(symbol), "file:///ws/a.tiny", positions, MINIMAL, Cancellation.NONE)))
                        .isEqualTo(oldClient),
                () -> assertThat(flatSymbolJson(StructureConversions.flatSymbols(
                                List.of(symbol), "file:///ws/a.tiny", positions,
                                tagsAndKinds, Cancellation.NONE)))
                        .isEqualTo(newClient));
    }

    @Test
    @DisplayName("every symbol kind uses the baseline fallback or its exact declared wire value")
    void mapsEveryKind() {
        final List<DocumentSymbol> symbols = new ArrayList<>();
        for (final SymbolKind kind : SymbolKind.values()) {
            symbols.add(DocumentSymbol.builder(kind.name(), kind, TextRange.of(0, 1), TextRange.of(0, 1)).build());
        }
        final ClientCapabilities allKinds = capabilities(
                "{\"textDocument\":{\"documentSymbol\":{\"symbolKind\":{\"valueSet\":[]}}}}");

        assertAll(
                () -> assertThat(StructureConversions.flatSymbols(
                                symbols, "file:///x", positions("x"), MINIMAL, Cancellation.NONE))
                        .extracting(LspSymbolInformation::kind)
                        .containsExactly(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13,
                                14, 15, 16, 17, 18, 2, 7, 13, 14, 5, 7, 12, 5),
                () -> assertThat(StructureConversions.flatSymbols(
                                symbols, "file:///x", positions("x"), allKinds, Cancellation.NONE))
                        .extracting(LspSymbolInformation::kind)
                        .containsExactly(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13,
                                14, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24, 25, 26));
    }

    @Test
    @DisplayName("deep symbol trees are iterative and hoist descendants at level 128")
    void capsSymbolNesting() {
        DocumentSymbol symbol = DocumentSymbol.builder(
                "s9999", SymbolKind.CLASS, TextRange.of(0, 1), TextRange.of(0, 1)).build();
        for (int index = 9_998; index >= 0; index--) {
            symbol = DocumentSymbol.builder(
                            "s" + index, SymbolKind.CLASS, TextRange.of(0, 1), TextRange.of(0, 1))
                    .child(symbol)
                    .build();
        }

        final List<LspDocumentSymbol> hierarchy = StructureConversions.hierarchicalSymbols(
                List.of(symbol), positions("x"), MINIMAL, Cancellation.NONE);
        LspDocumentSymbol level128 = hierarchy.getFirst();
        for (int level = 1; level < StructureConversions.MAX_NESTING; level++) {
            level128 = level128.children().getFirst();
        }
        final List<LspSymbolInformation> flat = StructureConversions.flatSymbols(
                List.of(symbol), "file:///x", positions("x"), MINIMAL, Cancellation.NONE);

        final LspDocumentSymbol capped = level128;
        assertAll(
                () -> assertThat(capped.children()).hasSize(9_872),
                () -> assertThat(capped.children().getFirst().name()).isEqualTo("s128"),
                () -> assertThat(capped.children().getLast().name()).isEqualTo("s9999"),
                () -> assertThat(capped.children()).allSatisfy(child -> assertThat(child.children()).isEmpty()),
                () -> assertThat(flat).hasSize(10_000),
                () -> assertThat(flat.get(9_999).containerName()).isEqualTo("s9998"));
    }

    @Test
    @DisplayName("hierarchical symbol hoisting preserves branching pre-order")
    void preservesBranchingHoistedSymbolOrder() {
        final DocumentSymbol a2x = DocumentSymbol.builder(
                "A2x", SymbolKind.CLASS, TextRange.of(0, 1), TextRange.of(0, 1)).build();
        final DocumentSymbol a = DocumentSymbol.builder(
                        "A", SymbolKind.CLASS, TextRange.of(0, 1), TextRange.of(0, 1))
                .children(List.of(
                        DocumentSymbol.builder("A1", SymbolKind.CLASS, TextRange.of(0, 1), TextRange.of(0, 1))
                                .build(),
                        DocumentSymbol.builder("A2", SymbolKind.CLASS, TextRange.of(0, 1), TextRange.of(0, 1))
                                .child(a2x)
                                .build()))
                .build();
        final DocumentSymbol b = DocumentSymbol.builder(
                        "B", SymbolKind.CLASS, TextRange.of(0, 1), TextRange.of(0, 1))
                .child(DocumentSymbol.builder(
                        "B1", SymbolKind.CLASS, TextRange.of(0, 1), TextRange.of(0, 1)).build())
                .build();
        final DocumentSymbol c = DocumentSymbol.builder(
                "C", SymbolKind.CLASS, TextRange.of(0, 1), TextRange.of(0, 1)).build();
        DocumentSymbol symbol = DocumentSymbol.builder(
                        "level127", SymbolKind.CLASS, TextRange.of(0, 1), TextRange.of(0, 1))
                .children(List.of(a, b, c))
                .build();
        for (int level = StructureConversions.MAX_NESTING - 2; level >= 0; level--) {
            symbol = DocumentSymbol.builder(
                            "level" + level, SymbolKind.CLASS, TextRange.of(0, 1), TextRange.of(0, 1))
                    .child(symbol)
                    .build();
        }
        final List<LspDocumentSymbol> hierarchy = StructureConversions.hierarchicalSymbols(
                List.of(symbol), positions("x"), MINIMAL, Cancellation.NONE);
        LspDocumentSymbol capped = hierarchy.getFirst();
        for (int level = 1; level < StructureConversions.MAX_NESTING; level++) {
            capped = capped.children().getFirst();
        }
        final LspDocumentSymbol level128 = capped;

        assertAll(
                () -> assertThat(level128.children()).extracting(LspDocumentSymbol::name)
                        .containsExactly("A", "A1", "A2", "A2x", "B", "B1", "C"),
                () -> assertThat(level128.children()).allSatisfy(child -> assertThat(child.children()).isEmpty()));
    }

    @Test
    @DisplayName("hierarchical symbol hoisting observes cancellation after the first interval")
    void cancelsDuringHoistingWalk() {
        final List<DocumentSymbol> descendants = new ArrayList<>();
        for (int index = 0; index <= 1_024; index++) {
            descendants.add(DocumentSymbol.builder(
                    "child" + index, SymbolKind.CLASS, TextRange.of(0, 1), TextRange.of(0, 1)).build());
        }
        DocumentSymbol symbol = DocumentSymbol.builder(
                "level127", SymbolKind.CLASS, TextRange.of(0, 1), TextRange.of(0, 1)).children(descendants).build();
        for (int level = StructureConversions.MAX_NESTING - 2; level >= 0; level--) {
            symbol = DocumentSymbol.builder(
                            "level" + level, SymbolKind.CLASS, TextRange.of(0, 1), TextRange.of(0, 1))
                    .child(symbol)
                    .build();
        }
        final DocumentSymbol root = symbol;
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> polls.incrementAndGet() >= 4;

        assertThatThrownBy(() -> StructureConversions.hierarchicalSymbols(
                        List.of(root), positions("x"), MINIMAL, cancellation))
                .isInstanceOf(CancelledException.class);
        assertThat(polls).hasValue(4);
    }

    @Test
    @DisplayName("fold-end white-space scans observe cancellation after the first interval")
    void cancelsDuringFoldEndWhitespaceScan() {
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> polls.incrementAndGet() >= 3;

        assertThatThrownBy(() -> StructureConversions.foldingRanges(
                        List.of(fold(0, 1, FoldingKind.OTHER, null)),
                        positions("x" + " ".repeat(1_025) + "\n"), LINE_ONLY, cancellation))
                .isInstanceOf(CancelledException.class);
        assertThat(polls).hasValue(3);
    }

    @Test
    @DisplayName("line-only folds scan a shared end line once")
    void scansSharedFoldEndLineOnce() {
        final int foldCount = 64;
        final String text = "{\n".repeat(foldCount) + " ".repeat(65_536);
        final List<FoldingRange> ranges = new ArrayList<>(foldCount);
        for (int index = 0; index < foldCount; index++) {
            ranges.add(fold(index * 2, foldCount * 2 + 1, FoldingKind.OTHER, null));
        }
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> polls.incrementAndGet() > 128;

        final List<LspFoldingRange> converted = StructureConversions.foldingRanges(
                ranges, positions(text), LINE_ONLY, cancellation);

        assertAll(
                () -> assertThat(converted).hasSize(foldCount),
                () -> assertThat(polls).hasValueLessThanOrEqualTo(128));
    }

    @Test
    @DisplayName("selection-chain conversion observes cumulative cancellation between inner range operations")
    void cancelsDuringSelectionRangeConversion() {
        final SelectionChain chain = new SelectionChain(0, List.of(TextRange.of(0, 1)));
        final List<SelectionChain> chains = Collections.nCopies(342, chain);
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> polls.incrementAndGet() >= 2;

        assertThatThrownBy(() -> StructureConversions.selectionRanges(chains, positions("x"), cancellation))
                .isInstanceOf(CancelledException.class);
        assertThat(polls).hasValue(2);
    }

    @Test
    @DisplayName("selection chains preserve caret order, collapse CRLF aliases and retain bounded extremes")
    void selectionChains() {
        final List<LspSelectionRange> ordinary = StructureConversions.selectionRanges(
                List.of(new SelectionChain(1, List.of(
                        TextRange.of(0, 2), TextRange.of(0, 4), TextRange.of(0, 6)))),
                positions("ab+c\nd"), Cancellation.NONE);
        final List<LspSelectionRange> crlf = StructureConversions.selectionRanges(
                List.of(new SelectionChain(1, List.of(
                        TextRange.of(0, 1), TextRange.of(0, 2), TextRange.of(0, 4)))),
                positions("a\r\nb"), Cancellation.NONE);
        final List<TextRange> deepRanges = new ArrayList<>();
        for (int index = 0; index < 200; index++) {
            deepRanges.add(TextRange.of(200 - index, 201 + index));
        }
        final LspSelectionRange deep = StructureConversions.selectionRanges(
                List.of(new SelectionChain(200, deepRanges)), positions("x".repeat(400)), Cancellation.NONE).getFirst();
        LspSelectionRange level127 = deep;
        for (int level = 1; level < 127; level++) {
            level127 = level127.parent();
        }
        final LspSelectionRange boundedOuter = level127;

        assertAll(
                () -> assertThat(selectionJson(ordinary)).isEqualTo("[{\"range\":{\"start\":{\"line\":0,"
                        + "\"character\":0},\"end\":{\"line\":0,\"character\":2}},\"parent\":{\"range\":{"
                        + "\"start\":{\"line\":0,\"character\":0},\"end\":{\"line\":0,\"character\":4}},"
                        + "\"parent\":{\"range\":{\"start\":{\"line\":0,\"character\":0},\"end\":{"
                        + "\"line\":1,\"character\":1}}}}}]"),
                () -> assertThat(crlf.getFirst().depth()).isEqualTo(2),
                () -> assertThat(selectionJson(crlf)).isEqualTo("[{\"range\":{\"start\":{\"line\":0,"
                        + "\"character\":0},\"end\":{\"line\":0,\"character\":1}},\"parent\":{\"range\":{"
                        + "\"start\":{\"line\":0,\"character\":0},\"end\":{\"line\":1,\"character\":1}}}}]"),
                () -> assertThat(deep.depth()).isEqualTo(128),
                () -> assertThat(deep.range().start().character()).isEqualTo(200),
                () -> assertThat(deep.range().end().character()).isEqualTo(201),
                () -> assertThat(boundedOuter.range().start().character()).isEqualTo(74),
                () -> assertThat(boundedOuter.range().end().character()).isEqualTo(327),
                () -> assertThat(boundedOuter.parent().range().start().character()).isEqualTo(1),
                () -> assertThat(boundedOuter.parent().range().end().character()).isEqualTo(400),
                () -> assertThat(StructureConversions.selectionRanges(
                        List.of(), positions(""), Cancellation.NONE)).isEmpty());
    }

    @Test
    @DisplayName("document links render workspace targets and capability-gate tooltips")
    void documentLinks() {
        final List<DocumentLink> links = List.of(
                new DocumentLink(TextRange.of(4, 5), VfsPath.of("file:///ws/b.tiny"), null, "open b"),
                new DocumentLink(TextRange.of(10, 11), null, "https://example.org/x", null));
        final ClientCapabilities tooltip = capabilities(
                "{\"textDocument\":{\"documentLink\":{\"tooltipSupport\":true}}}");
        final List<LspDocumentLink> withTooltip = StructureConversions.documentLinks(
                links, positions("inc b\nsee x"), ignored -> "file:///ws/B.tiny", tooltip, Cancellation.NONE);
        final List<LspDocumentLink> withoutTooltip = StructureConversions.documentLinks(
                links, positions("inc b\nsee x"), ignored -> "file:///ws/B.tiny", MINIMAL, Cancellation.NONE);

        assertAll(
                () -> assertThat(linkJson(withTooltip)).isEqualTo("[{\"range\":{\"start\":{\"line\":0,"
                        + "\"character\":4},\"end\":{\"line\":0,\"character\":5}},\"target\":"
                        + "\"file:///ws/B.tiny\",\"tooltip\":\"open b\"},{\"range\":{\"start\":{"
                        + "\"line\":1,\"character\":4},\"end\":{\"line\":1,\"character\":5}},"
                        + "\"target\":\"https://example.org/x\"}]"),
                () -> assertThat(linkJson(withoutTooltip)).doesNotContain("tooltip"),
                () -> assertThatNullPointerException().isThrownBy(() -> StructureConversions.documentLinks(
                                links, positions("inc b\nsee x"), ignored -> null, tooltip, Cancellation.NONE))
                        .withMessageContaining("uris returned null for"));
    }

    @Test
    @DisplayName("structure conversions reject null arguments and observe pre-cancellation")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullsAndObservesCancellation() {
        final PositionConverter positions = positions("a\nb");
        final List<FoldingRange> folds = List.of(fold(0, 3, FoldingKind.OTHER, null));
        final DocumentSymbol symbol = DocumentSymbol.builder(
                "a", SymbolKind.CLASS, TextRange.of(0, 1), TextRange.of(0, 1)).build();
        final SelectionChain chain = new SelectionChain(0, List.of(TextRange.of(0, 1)));
        final DocumentLink link = new DocumentLink(
                TextRange.of(0, 1), null, "https://example.org", null);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() ->
                                StructureConversions.foldingRanges(null, positions, MINIMAL, Cancellation.NONE))
                        .withMessage("ranges"),
                () -> assertThatNullPointerException().isThrownBy(() ->
                                StructureConversions.foldingRanges(folds, null, MINIMAL, Cancellation.NONE))
                        .withMessage("positions"),
                () -> assertThatNullPointerException().isThrownBy(() ->
                                StructureConversions.foldingRanges(folds, positions, null, Cancellation.NONE))
                        .withMessage("client"),
                () -> assertThatNullPointerException().isThrownBy(() ->
                                StructureConversions.foldingRanges(folds, positions, MINIMAL, null))
                        .withMessage("cancellation"),
                () -> assertThatNullPointerException().isThrownBy(() -> StructureConversions.foldingRanges(
                                Collections.singletonList(null), positions, MINIMAL, Cancellation.NONE))
                        .withMessage("ranges[0]"));
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() ->
                                StructureConversions.hierarchicalSymbols(null, positions, MINIMAL, Cancellation.NONE))
                        .withMessage("symbols"),
                () -> assertThatNullPointerException().isThrownBy(() ->
                                StructureConversions.hierarchicalSymbols(List.of(symbol), null,
                                        MINIMAL, Cancellation.NONE))
                        .withMessage("positions"),
                () -> assertThatNullPointerException().isThrownBy(() ->
                                StructureConversions.hierarchicalSymbols(List.of(symbol), positions,
                                        null, Cancellation.NONE))
                        .withMessage("client"),
                () -> assertThatNullPointerException().isThrownBy(() ->
                                StructureConversions.hierarchicalSymbols(List.of(symbol), positions, MINIMAL, null))
                        .withMessage("cancellation"),
                () -> assertThatNullPointerException().isThrownBy(() ->
                                StructureConversions.hierarchicalSymbols(
                                        Collections.singletonList(null), positions, MINIMAL, Cancellation.NONE))
                        .withMessage("symbols[0]"));
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() ->
                                StructureConversions.flatSymbols(null, "file:///x", positions,
                                        MINIMAL, Cancellation.NONE))
                        .withMessage("symbols"),
                () -> assertThatNullPointerException().isThrownBy(() ->
                                StructureConversions.flatSymbols(List.of(symbol), null, positions,
                                        MINIMAL, Cancellation.NONE))
                        .withMessage("uri"),
                () -> assertThatNullPointerException().isThrownBy(() ->
                                StructureConversions.flatSymbols(List.of(symbol), "file:///x", null,
                                        MINIMAL, Cancellation.NONE))
                        .withMessage("positions"),
                () -> assertThatNullPointerException().isThrownBy(() ->
                                StructureConversions.flatSymbols(List.of(symbol), "file:///x", positions,
                                        null, Cancellation.NONE))
                        .withMessage("client"),
                () -> assertThatNullPointerException().isThrownBy(() ->
                                StructureConversions.flatSymbols(List.of(symbol), "file:///x", positions,
                                        MINIMAL, null))
                        .withMessage("cancellation"),
                () -> assertThatNullPointerException().isThrownBy(() -> StructureConversions.flatSymbols(
                                Collections.singletonList(null), "file:///x", positions,
                                MINIMAL, Cancellation.NONE))
                        .withMessage("symbol"));
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() ->
                                StructureConversions.selectionRanges(null, positions, Cancellation.NONE))
                        .withMessage("chains"),
                () -> assertThatNullPointerException().isThrownBy(() ->
                                StructureConversions.selectionRanges(List.of(chain), null, Cancellation.NONE))
                        .withMessage("positions"),
                () -> assertThatNullPointerException().isThrownBy(() ->
                                StructureConversions.selectionRanges(List.of(chain), positions, null))
                        .withMessage("cancellation"),
                () -> assertThatNullPointerException().isThrownBy(() -> StructureConversions.selectionRanges(
                                Collections.singletonList(null), positions, Cancellation.NONE))
                        .withMessage("chains[0]"));
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() ->
                                StructureConversions.documentLinks(null, positions, ignored -> "file:///x",
                                        MINIMAL, Cancellation.NONE))
                        .withMessage("links"),
                () -> assertThatNullPointerException().isThrownBy(() ->
                                StructureConversions.documentLinks(List.of(link), null, ignored -> "file:///x",
                                        MINIMAL, Cancellation.NONE))
                        .withMessage("positions"),
                () -> assertThatNullPointerException().isThrownBy(() ->
                                StructureConversions.documentLinks(List.of(link), positions, null,
                                        MINIMAL, Cancellation.NONE))
                        .withMessage("uris"),
                () -> assertThatNullPointerException().isThrownBy(() ->
                                StructureConversions.documentLinks(List.of(link), positions, ignored -> "file:///x",
                                        null, Cancellation.NONE))
                        .withMessage("client"),
                () -> assertThatNullPointerException().isThrownBy(() ->
                                StructureConversions.documentLinks(List.of(link), positions, ignored -> "file:///x",
                                        MINIMAL, null))
                        .withMessage("cancellation"),
                () -> assertThatNullPointerException().isThrownBy(() -> StructureConversions.documentLinks(
                                Collections.singletonList(null), positions, ignored -> "file:///x",
                                MINIMAL, Cancellation.NONE))
                        .withMessage("links[0]"));

        try (CancellationSource source = CancellationSource.create()) {
            source.cancel();
            assertAll(
                    () -> assertThatThrownBy(() -> StructureConversions.foldingRanges(
                                    folds, positions, MINIMAL, source.token()))
                            .isInstanceOf(CancelledException.class),
                    () -> assertThatThrownBy(() -> StructureConversions.hierarchicalSymbols(
                                    List.of(symbol), positions, MINIMAL, source.token()))
                            .isInstanceOf(CancelledException.class),
                    () -> assertThatThrownBy(() -> StructureConversions.flatSymbols(
                                    List.of(symbol), "file:///x", positions, MINIMAL, source.token()))
                            .isInstanceOf(CancelledException.class),
                    () -> assertThatThrownBy(() -> StructureConversions.selectionRanges(
                                    List.of(chain), positions, source.token()))
                            .isInstanceOf(CancelledException.class),
                    () -> assertThatThrownBy(() -> StructureConversions.documentLinks(
                                    List.of(link), positions, ignored -> "file:///x",
                                    MINIMAL, source.token()))
                            .isInstanceOf(CancelledException.class));
        }
    }

    /**
     * Converts one unclassified fold and encodes its result list.
     *
     * @param text source text
     * @param start inclusive fold start
     * @param end exclusive fold end
     * @param client client capabilities
     * @return compact JSON result
     */
    @NotNull
    private static String foldJson(@NotNull final String text,
            final int start,
            final int end,
            @NotNull final ClientCapabilities client) {
        return foldJson(text, List.of(fold(start, end, FoldingKind.OTHER, null)), client);
    }

    /**
     * Converts folding ranges and encodes their result list.
     *
     * @param text source text
     * @param ranges folding ranges
     * @param client client capabilities
     * @return compact JSON result
     */
    @NotNull
    private static String foldJson(@NotNull final String text,
            @NotNull final List<FoldingRange> ranges,
            @NotNull final ClientCapabilities client) {
        final List<LspFoldingRange> result = StructureConversions.foldingRanges(
                ranges, positions(text), client, Cancellation.NONE);
        return Json.write(JsonCodecs.listOf(LspFoldingRange.CODEC).encode(result));
    }

    /**
     * Creates one IDE folding range.
     *
     * @param start inclusive start
     * @param end exclusive end
     * @param kind folding category
     * @param collapsedText optional collapsed text
     * @return immutable IDE range
     */
    @NotNull
    private static FoldingRange fold(final int start,
            final int end,
            @NotNull final FoldingKind kind,
            @org.jetbrains.annotations.Nullable final String collapsedText) {
        return new FoldingRange(start, end, kind, collapsedText);
    }

    /**
     * Creates a line-only folding client with one literal range-limit value.
     *
     * @param limitJson literal JSON value
     * @return capability view
     */
    @NotNull
    private static ClientCapabilities foldingClient(@NotNull final String limitJson) {
        return capabilities("{\"textDocument\":{\"foldingRange\":{\"lineFoldingOnly\":true,"
                + "\"rangeLimit\":" + limitJson + "}}}");
    }

    /**
     * Creates the nested symbol fixture used by both protocol forms.
     *
     * @return namespace with one deprecated key child
     */
    @NotNull
    private static DocumentSymbol symbolTree() {
        final DocumentSymbol child = DocumentSymbol.builder(
                        "k", SymbolKind.KEY, TextRange.of(7, 12), TextRange.of(7, 8))
                .detail("1")
                .deprecated(true)
                .build();
        return DocumentSymbol.builder(
                        "ns", SymbolKind.NAMESPACE, TextRange.of(0, 14), TextRange.of(0, 2))
                .child(child)
                .build();
    }

    /**
     * Encodes hierarchical symbols.
     *
     * @param symbols protocol symbols
     * @return compact JSON list
     */
    @NotNull
    private static String symbolJson(@NotNull final List<LspDocumentSymbol> symbols) {
        return Json.write(JsonCodecs.listOf(LspDocumentSymbol.CODEC).encode(symbols));
    }

    /**
     * Encodes flat symbols.
     *
     * @param symbols protocol symbols
     * @return compact JSON list
     */
    @NotNull
    private static String flatSymbolJson(@NotNull final List<LspSymbolInformation> symbols) {
        return Json.write(JsonCodecs.listOf(LspSymbolInformation.CODEC).encode(symbols));
    }

    /**
     * Encodes selection ranges.
     *
     * @param ranges protocol selection roots
     * @return compact JSON list
     */
    @NotNull
    private static String selectionJson(@NotNull final List<LspSelectionRange> ranges) {
        return Json.write(JsonCodecs.listOf(LspSelectionRange.CODEC).encode(ranges));
    }

    /**
     * Encodes document links.
     *
     * @param links protocol links
     * @return compact JSON list
     */
    @NotNull
    private static String linkJson(@NotNull final List<LspDocumentLink> links) {
        return Json.write(JsonCodecs.listOf(LspDocumentLink.CODEC).encode(links));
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
