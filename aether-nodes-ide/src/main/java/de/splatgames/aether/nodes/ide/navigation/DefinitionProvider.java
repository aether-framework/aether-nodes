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
 * Computes definition targets for one offset in a current file snapshot.
 *
 * <p>The host validates the offset in {@code 0..context.text().length()} before invocation. An empty list means that no
 * definition applies. Provider order expresses relevance and is preserved; exact duplicates are removed after their
 * first occurrence. A target in another file uses a file id obtained through
 * {@link FeatureContext#locate(de.splatgames.aether.nodes.source.Span)} or through the analysis handle for a path the
 * host has already seen.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=definitionTargets :
 * final DefinitionProvider provider = (context, offset) -> {
 *     final SyntaxToken selected = wordAt(context, offset);
 *     if (selected == null) {
 *         return List.of();
 *     }
 *     return words(context).stream()
 *             .filter(token -> token.kind().equals(kind(WordKind.WORD)))
 *             .filter(token -> token.text().equals(selected.text()))
 *             .findFirst()
 *             .map(token -> List.of(NavigationTarget.of(context.file(), token.range())))
 *             .orElseGet(List::of);
 * };
 * final LanguageFeatures features = LanguageFeatures.builder("words")
 *         .syntax(SYNTAX)
 *         .definition(provider)
 *         .build();
 * try (AnalysisHost host = AnalysisHost.builder(features).build()) {
 *     final Analysis analysis = open(host, "mem:///definition.words", "a bcd a");
 *     final FileId file = analysis.fileId(VfsPath.of("mem:///definition.words"));
 *     return analysis.definition(new FilePosition(file, 6), Cancellation.NONE).stream()
 *             .map(target -> target.focusRange().start() + ".." + target.focusRange().end())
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
 * @see NavigationTarget
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface DefinitionProvider {

    /**
     * Computes ordered definition targets at an inclusive caret offset.
     *
     * @param context the active request context
     * @param offset the current-text UTF-16 offset in {@code 0..context.text().length()}
     * @return definition targets in descending provider relevance; empty when none applies
     * @throws NullPointerException if {@code context} is {@code null}
     */
    @NotNull
    List<NavigationTarget> definition(@NotNull final FeatureContext context,
                                      @Range(from = 0, to = Integer.MAX_VALUE) final int offset);
}
