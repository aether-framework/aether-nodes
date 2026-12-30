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


package de.splatgames.aether.nodes.ide.navigation;

import de.splatgames.aether.nodes.ide.FeatureContext;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.List;

/**
 * Computes the occurrences of the symbol under the caret in the requested document, for an editor to highlight.
 *
 * <p>A language needs this provider only to classify occurrences as reads and writes or to answer differently from its
 * references. Without one, a language that registers a {@link ReferencesProvider} still answers highlight requests:
 * the host asks the references provider with the declaration included, keeps the ranges in the requested file and
 * marks each {@link DocumentHighlightKind#TEXT}. The references provider runs in full for the whole workspace, so a
 * language whose references are expensive should register its own highlight provider. A registered highlight
 * provider replaces that derivation completely.
 *
 * <p>The host validates the offset in {@code 0..context.text().length()} before invocation. Every returned range lies
 * in {@code context.file()} and ends within {@code context.text()}; a range beyond the text fails the request.
 * Input order and duplicates are allowed: the host sorts by start and end, and for several highlights of one range
 * keeps the most specific kind in the order {@code TEXT}, {@code READ}, {@code WRITE}.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=documentHighlightKinds :
 * final DocumentHighlightProvider provider = (context, offset) -> {
 *     final SyntaxToken selected = wordAt(context, offset);
 *     if (selected == null) {
 *         return List.of();
 *     }
 *     final List<DocumentHighlight> highlights = new ArrayList<>();
 *     for (final SyntaxToken token : words(context)) {
 *         if (token.kind().equals(kind(WordKind.WORD)) && token.text().equals(selected.text())) {
 *             highlights.add(new DocumentHighlight(token.range(), highlights.isEmpty()
 *                     ? DocumentHighlightKind.WRITE : DocumentHighlightKind.READ));
 *         }
 *     }
 *     return highlights;
 * };
 * final LanguageFeatures features = LanguageFeatures.builder("words")
 *         .syntax(SYNTAX)
 *         .documentHighlights(provider)
 *         .build();
 * try (AnalysisHost host = AnalysisHost.builder(features).build()) {
 *     final Analysis analysis = open(host, "mem:///highlights.words", "a bcd a");
 *     final FileId file = analysis.fileId(VfsPath.of("mem:///highlights.words"));
 *     return analysis.documentHighlights(new FilePosition(file, 6), Cancellation.NONE).stream()
 *             .map(highlight -> highlight.kind() + "@"
 *                     + highlight.range().start() + ".." + highlight.range().end())
 *             .toList();
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety and lifetime</h2>
 * Implementations must be thread-safe because several requests may invoke one provider concurrently. A language server
 * makes a call up to four times for one request when changes interrupt it. A call runs on the request thread
 * under an open snapshot. Implementations poll {@link FeatureContext#cancellation()} during work proportional to input
 * and retain neither the context nor mutable inputs reachable from results.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentHighlight
 * @see ReferencesProvider
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface DocumentHighlightProvider {

    /**
     * Computes the highlights for the symbol at an inclusive caret offset.
     *
     * @param context the active request context
     * @param offset the current-text UTF-16 offset in {@code 0..context.text().length()}
     * @return highlights in the requested document in any order; empty when no symbol is at the offset
     * @throws NullPointerException if {@code context} is {@code null}
     */
    @NotNull
    List<DocumentHighlight> documentHighlights(@NotNull final FeatureContext context,
                                               @Range(from = 0, to = Integer.MAX_VALUE) final int offset);
}
