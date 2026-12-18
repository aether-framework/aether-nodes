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

package de.splatgames.aether.nodes.ide;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.highlight.HighlightKind;
import de.splatgames.aether.nodes.ide.highlight.TokenClassifier;
import de.splatgames.aether.nodes.ide.structure.DocumentSymbol;
import de.splatgames.aether.nodes.ide.structure.Folding;
import de.splatgames.aether.nodes.ide.structure.FoldingKind;
import de.splatgames.aether.nodes.ide.structure.SymbolKind;
import de.splatgames.aether.nodes.ide.structure.Symbols;
import de.splatgames.aether.nodes.kind.KindSet;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies linear syntax features on concentrated trivia and very deep trees.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class DeepStructureTest {

    @Test
    @DisplayName("positions forty thousand EOF-owned comments without rescanning trivia")
    void positionsManyCommentsLinearly() {
        final int count = 40_000;
        final String text = "/*x\n*/".repeat(count);
        final TokenClassifier classifier = TokenClassifier.builder()
                .map(StructureTestLanguage.kind(StructureTestLanguage.TestKind.COMMENT), HighlightKind.COMMENT)
                .build();
        final LanguageFeatures features = LanguageFeatures.builder("comment-scale")
                .syntax(StructureTestLanguage.SYNTAX)
                .highlighting(classifier)
                .folding(Folding.multiLineTokens(
                        KindSet.of(StructureTestLanguage.kind(StructureTestLanguage.TestKind.COMMENT)),
                        FoldingKind.COMMENT))
                .build();
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final VfsPath path = VfsPath.of("mem:///many-comments.st");
            final FileId file = StructureTestLanguage.open(host, path, text);
            final Analysis analysis = host.snapshot();

            assertThat(analysis.highlights(file, null, Cancellation.NONE)).hasSize(count);
            assertThat(analysis.folding(file, Cancellation.NONE)).hasSize(count);
        }
    }

    @Test
    @DisplayName("runs every tree-derived syntax feature on fifty thousand nested blocks")
    void handlesDeepTreesIteratively() {
        final int depth = 50_000;
        final String text = "a{".repeat(depth) + "}".repeat(depth);
        final TokenClassifier classifier = TokenClassifier.builder()
                .map(StructureTestLanguage.kind(StructureTestLanguage.TestKind.WORD), HighlightKind.VARIABLE)
                .build();
        final LanguageFeatures features = LanguageFeatures.builder("deep-structure")
                .syntax(StructureTestLanguage.deepSyntax())
                .highlighting(classifier)
                .folding(Folding.byNodeKinds(
                        KindSet.of(StructureTestLanguage.kind(StructureTestLanguage.TestKind.BLOCK)),
                        KindSet.of(StructureTestLanguage.kind(StructureTestLanguage.TestKind.RBRACE))))
                .symbols(Symbols.byNodeKinds(
                        Map.of(StructureTestLanguage.kind(StructureTestLanguage.TestKind.BLOCK), SymbolKind.NAMESPACE),
                        KindSet.of(StructureTestLanguage.kind(StructureTestLanguage.TestKind.WORD))))
                .build();
        try (AnalysisHost host = StructureTestLanguage.host(features)) {
            final VfsPath path = VfsPath.of("mem:///deep.st");
            final FileId file = StructureTestLanguage.open(host, path, text);
            final Analysis analysis = host.snapshot();

            assertThat(analysis.highlights(file, null, Cancellation.NONE)).hasSize(depth);
            assertThat(analysis.folding(file, Cancellation.NONE)).hasSize(depth);
            final DocumentSymbol root = analysis.symbols(file, Cancellation.NONE).getFirst();
            assertThat(symbolDepth(root)).isEqualTo(depth);
            assertThat(analysis.selectionRanges(
                    file, new int[]{(depth - 1) * 2}, Cancellation.NONE).getFirst().ranges()).hasSize(depth + 1);
        }
    }

    /**
     * Counts one single-child symbol chain iteratively.
     *
     * @param root the root symbol
     * @return the chain depth
     */
    private static int symbolDepth(@NotNull final DocumentSymbol root) {
        int depth = 0;
        DocumentSymbol current = root;
        while (current != null) {
            depth++;
            current = current.children().isEmpty() ? null : current.children().getFirst();
        }
        return depth;
    }
}
