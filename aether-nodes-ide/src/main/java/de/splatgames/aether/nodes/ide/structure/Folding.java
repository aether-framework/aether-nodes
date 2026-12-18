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

import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import de.splatgames.aether.nodes.syntax.green.GreenTrivia;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Creates common tree-driven folding providers.
 *
 * <p>Factories compare kind registries before membership checks, so a set from another language simply matches nothing.
 * Node ranges are derived in one iterative document-order walk. Multi-line token ranges include trivia and visit the
 * zero-width EOF token so comments at the end of a file remain visible.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=foldingByNodeKinds :
 * final LanguageFeatures features = LanguageFeatures.builder("blocks")
 *         .syntax(SYNTAX)
 *         .folding(Folding.byNodeKinds(
 *                 KindSet.of(kind(BlockKind.BLOCK)),
 *                 KindSet.of(kind(BlockKind.RBRACE))))
 *         .build();
 * try (AnalysisHost host = AnalysisHost.builder(features).build()) {
 *     final Analysis analysis = open(host, "mem:///folding.blocks", TEXT);
 *     final FileId file = analysis.fileId(VfsPath.of("mem:///folding.blocks"));
 *     return analysis.folding(file, Cancellation.NONE).stream()
 *             .map(range -> range.start() + ".." + range.end())
 *             .toList();
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Returned providers are immutable and thread-safe when their captured values are immutable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FoldingProvider
 */
public final class Folding {

    /**
     * Cancellation polling mask for every 1,024 token or trivia pieces.
     */
    private static final int POLL_MASK = 1_023;

    /**
     * Prevents construction of the static provider factory.
     */
    private Folding() {
        throw new AssertionError("no instances");
    }

    /**
     * Creates a provider that folds selected syntax nodes.
     *
     * <p>A fold starts at the first descendant token's semantic start. It ends at the semantic start of a selected
     * closing token, excluding that token, or at the last token's semantic end otherwise. Empty ranges are omitted.
     *
     * @param nodes node kinds that produce folds
     * @param closing token kinds excluded from the end of a fold
     * @return a new unclassified node-folding provider
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static FoldingProvider byNodeKinds(@NotNull final KindSet nodes, @NotNull final KindSet closing) {
        Objects.requireNonNull(nodes, "nodes");
        Objects.requireNonNull(closing, "closing");
        return (final FeatureContext context) -> {
            final ArrayList<FoldingRange> result = new ArrayList<>();
            NodeRangeWalk.walk(context.syntax().tree().root(), context.cancellation(), new NodeRangeWalk.Visitor() {
                /**
                 * Needs no entry state because edge tokens arrive on leave.
                 *
                 * @param node the entered node
                 */
                @Override
                public void enter(@NotNull final SyntaxNode node) {
                    // NodeRangeWalk owns the active range stack.
                }

                /**
                 * Emits a selected completed node range.
                 *
                 * @param node the completed node
                 * @param first the first descendant token, or {@code null}
                 * @param last the last descendant token, or {@code null}
                 */
                @Override
                public void leave(@NotNull final SyntaxNode node,
                                  @Nullable final SyntaxToken first,
                                  @Nullable final SyntaxToken last) {
                    if (!contains(nodes, node.kind()) || first == null || last == null) {
                        return;
                    }
                    final int start = first.range().start();
                    final int end = contains(closing, last.kind()) ? last.range().start() : last.range().end();
                    if (end > start) {
                        result.add(new FoldingRange(start, end, FoldingKind.OTHER, null));
                    }
                }
            });
            return List.copyOf(result);
        };
    }

    /**
     * Creates a provider that folds selected multi-line token or trivia text.
     *
     * <p>Every selected piece containing a carriage return or line feed produces its exact text range. Protocol
     * adapters decide whether a resulting range spans enough logical lines to advertise.
     *
     * @param tokens token and trivia kinds to inspect
     * @param kind the category assigned to each fold
     * @return a new token-and-trivia folding provider
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static FoldingProvider multiLineTokens(@NotNull final KindSet tokens, @NotNull final FoldingKind kind) {
        Objects.requireNonNull(tokens, "tokens");
        Objects.requireNonNull(kind, "kind");
        return (final FeatureContext context) -> {
            final ArrayList<FoldingRange> result = new ArrayList<>();
            SyntaxToken token = context.syntax().tree().root().firstToken();
            int steps = 0;
            while (token != null) {
                if ((steps++ & POLL_MASK) == 0) {
                    context.cancellation().checkCancelled();
                }
                final GreenToken green = token.green();
                int position = token.fullRange().start();
                for (final GreenTrivia trivia : green.leadingTrivia()) {
                    if ((steps++ & POLL_MASK) == 0) {
                        context.cancellation().checkCancelled();
                    }
                    final int end = position + trivia.text().length();
                    addMultiLine(result, tokens, kind, trivia.kind(), trivia.text(), position, end);
                    position = end;
                }
                final int tokenEnd = position + green.tokenText().length();
                addMultiLine(result, tokens, kind, token.kind(), green.tokenText(), position, tokenEnd);
                position = tokenEnd;
                for (final GreenTrivia trivia : green.trailingTrivia()) {
                    if ((steps++ & POLL_MASK) == 0) {
                        context.cancellation().checkCancelled();
                    }
                    final int end = position + trivia.text().length();
                    addMultiLine(result, tokens, kind, trivia.kind(), trivia.text(), position, end);
                    position = end;
                }
                token = token.nextToken();
            }
            return List.copyOf(result);
        };
    }

    /**
     * Creates a provider that concatenates sub-provider results in argument order.
     *
     * @param providers the providers to invoke in order
     * @return a new composite provider
     * @throws NullPointerException if the array or an element is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static FoldingProvider combine(@NotNull final FoldingProvider... providers) {
        Objects.requireNonNull(providers, "providers");
        final FoldingProvider[] copy = providers.clone();
        for (int index = 0; index < copy.length; index++) {
            Objects.requireNonNull(copy[index], "providers[" + index + "]");
        }
        return (final FeatureContext context) -> {
            final ArrayList<FoldingRange> result = new ArrayList<>();
            for (final FoldingProvider provider : copy) {
                result.addAll(Objects.requireNonNull(provider.folding(context), "folding provider result"));
            }
            return List.copyOf(result);
        };
    }

    /**
     * Emits a selected piece only when its own text contains a line break.
     *
     * @param result the result under construction
     * @param kinds the selected kind set
     * @param foldingKind the emitted folding category
     * @param syntaxKind the current token or trivia kind
     * @param text the exact current piece text
     * @param start the piece start
     * @param end the piece end
     */
    private static void addMultiLine(@NotNull final List<FoldingRange> result,
                                     @NotNull final KindSet kinds,
                                     @NotNull final FoldingKind foldingKind,
                                     @NotNull final SyntaxKind syntaxKind,
                                     @NotNull final String text,
                                     final int start,
                                     final int end) {
        if (start < end && contains(kinds, syntaxKind) && containsLineBreak(text)) {
            result.add(new FoldingRange(start, end, foldingKind, null));
        }
    }

    /**
     * Tests set membership without asking a foreign registry to resolve the kind.
     *
     * @param set the immutable kind set
     * @param kind the candidate kind
     * @return {@code true} when registries match and the id is present
     */
    private static boolean contains(@NotNull final KindSet set, @NotNull final SyntaxKind kind) {
        return set.registry() == kind.registry() && set.containsId(kind.id());
    }

    /**
     * Scans one exact token or trivia text for supported line terminators.
     *
     * @param text the exact piece text
     * @return {@code true} when a carriage return or line feed occurs
     */
    private static boolean containsLineBreak(@NotNull final String text) {
        for (int index = 0; index < text.length(); index++) {
            final char character = text.charAt(index);
            if (character == '\r' || character == '\n') {
                return true;
            }
        }
        return false;
    }
}
