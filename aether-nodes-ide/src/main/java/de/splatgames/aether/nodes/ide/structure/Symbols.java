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

package de.splatgames.aether.nodes.ide.structure;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxElement;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Creates common tree-driven document-symbol providers.
 *
 * <p>Mapped nodes become symbols when a direct child token selected by the name-kind set contains a non-blank name.
 * Descendant symbols of a skipped node are promoted to the nearest enclosing symbol. All ranges are derived during one
 * iterative semantic edge-token walk, and kind-set membership is safe across unrelated registries.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=symbolsByNodeKinds :
 * final LanguageFeatures features = LanguageFeatures.builder("blocks")
 *         .syntax(SYNTAX)
 *         .symbols(Symbols.byNodeKinds(
 *                 Map.of(kind(BlockKind.BLOCK), SymbolKind.NAMESPACE),
 *                 KindSet.of(kind(BlockKind.WORD))))
 *         .build();
 * try (AnalysisHost host = AnalysisHost.builder(features).build()) {
 *     final Analysis analysis = open(host, "mem:///symbols.blocks", TEXT);
 *     final FileId file = analysis.fileId(VfsPath.of("mem:///symbols.blocks"));
 *     final DocumentSymbol outer = analysis.symbols(file, Cancellation.NONE).getFirst();
 *     return outer.name() + "/" + outer.children().getFirst().name();
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Returned providers are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SymbolProvider
 */
public final class Symbols {

    /**
     * Cancellation polling mask for every 1,024 inspected child elements.
     */
    private static final int POLL_MASK = 1_023;

    /**
     * Prevents construction of the static provider factory.
     */
    private Symbols() {
        throw new AssertionError("no instances");
    }

    /**
     * Creates a provider that maps selected node kinds to symbol categories.
     *
     * @param kinds exact node-kind to symbol-kind mappings
     * @param nameTokens token kinds accepted as direct-child symbol names
     * @return a new immutable tree-driven provider
     * @throws NullPointerException if the map, a key or value, or {@code nameTokens} is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static SymbolProvider byNodeKinds(@NotNull final Map<SyntaxKind, SymbolKind> kinds,
                                             @NotNull final KindSet nameTokens) {
        final Map<SyntaxKind, SymbolKind> mappings = Map.copyOf(Objects.requireNonNull(kinds, "kinds"));
        Objects.requireNonNull(nameTokens, "nameTokens");
        return (final FeatureContext context) -> {
            final ArrayList<DocumentSymbol> topLevel = new ArrayList<>();
            final ArrayDeque<Candidate> symbols = new ArrayDeque<>();
            final Cancellation cancellation = context.cancellation();
            NodeRangeWalk.walk(context.syntax().tree().root(), cancellation, new NodeRangeWalk.Visitor() {
                /**
                 * Starts a child collector only for mapped nodes.
                 *
                 * @param node the entered node
                 */
                @Override
                public void enter(@NotNull final SyntaxNode node) {
                    final SymbolKind symbolKind = mappings.get(node.kind());
                    if (symbolKind != null) {
                        symbols.push(new Candidate(symbolKind, findName(node, nameTokens, cancellation)));
                    }
                }

                /**
                 * Builds or promotes one completed mapped-node candidate.
                 *
                 * @param node the completed node
                 * @param first the first descendant token, or {@code null}
                 * @param last the last descendant token, or {@code null}
                 */
                @Override
                public void leave(@NotNull final SyntaxNode node,
                                  @Nullable final SyntaxToken first,
                                  @Nullable final SyntaxToken last) {
                    if (!mappings.containsKey(node.kind())) {
                        return;
                    }
                    final Candidate candidate = symbols.pop();
                    final SyntaxToken nameToken = candidate.nameToken;
                    if (first == null || last == null || nameToken == null || nameToken.text().isBlank()) {
                        attach(candidate.children, symbols, topLevel);
                        return;
                    }
                    final TextRange range = TextRange.of(first.range().start(), last.range().end());
                    final DocumentSymbol symbol = DocumentSymbol.builder(
                                    nameToken.text(), candidate.kind, range, nameToken.range())
                            .children(candidate.children)
                            .build();
                    attach(List.of(symbol), symbols, topLevel);
                }
            });
            return List.copyOf(topLevel);
        };
    }

    /**
     * Finds the first selected direct child token.
     *
     * @param node the symbol candidate node
     * @param nameTokens accepted token kinds
     * @param cancellation request-and-revision cancellation
     * @return the first matching token, or {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    private static SyntaxToken findName(@NotNull final SyntaxNode node,
                                        @NotNull final KindSet nameTokens,
                                        @NotNull final Cancellation cancellation) {
        for (int index = 0; index < node.elementCount(); index++) {
            if ((index & POLL_MASK) == 0) {
                cancellation.checkCancelled();
            }
            final SyntaxElement element = node.element(index);
            if (element instanceof SyntaxToken token && contains(nameTokens, token.kind())) {
                return token;
            }
        }
        return null;
    }

    /**
     * Appends completed symbols to the nearest active symbol or the top level.
     *
     * @param completed completed symbols in document order
     * @param parents active symbol collectors
     * @param topLevel top-level output
     */
    private static void attach(@NotNull final List<DocumentSymbol> completed,
                               @NotNull final ArrayDeque<Candidate> parents,
                               @NotNull final List<DocumentSymbol> topLevel) {
        final Candidate parent = parents.peek();
        if (parent == null) {
            topLevel.addAll(completed);
        } else {
            parent.children.addAll(completed);
        }
    }

    /**
     * Tests kind-set membership without passing a foreign kind to the set.
     *
     * @param set the immutable kind set
     * @param kind the candidate syntax kind
     * @return {@code true} when registries match and the id is selected
     */
    private static boolean contains(@NotNull final KindSet set, @NotNull final SyntaxKind kind) {
        return set.registry() == kind.registry() && set.containsId(kind.id());
    }

    /**
     * Holds one active mapped node's scalar data and completed children.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Candidate {

        /**
         * Symbol category captured from the mapping.
         */
        @NotNull
        private final SymbolKind kind;

        /**
         * First selected direct child token, or {@code null}.
         */
        @Nullable
        private final SyntaxToken nameToken;

        /**
         * Completed nested symbols in document order.
         */
        @NotNull
        private final List<DocumentSymbol> children = new ArrayList<>();

        /**
         * Starts one mapped-node candidate.
         *
         * @param kind the mapped symbol category
         * @param nameToken the selected direct child token, or {@code null}
         */
        private Candidate(@NotNull final SymbolKind kind, @Nullable final SyntaxToken nameToken) {
            this.kind = kind;
            this.nameToken = nameToken;
        }
    }
}
