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
import de.splatgames.aether.nodes.ide.FileRange;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.List;
import java.util.Objects;

/**
 * Computes references for one offset in a current file snapshot.
 *
 * <p>The host validates the offset in {@code 0..context.text().length()} before invocation. The provider determines
 * which result is the declaration and includes it exactly when requested. Input order and exact duplicates are allowed;
 * the host sorts results by canonical path, start and end and then removes exact duplicates.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=referencesSorted :
 * final ReferencesProvider provider = (context, offset, includeDeclaration) -> {
 *     final SyntaxToken selected = wordAt(context, offset);
 *     if (selected == null) {
 *         return List.of();
 *     }
 *     return words(context).stream()
 *             .filter(token -> token.kind().equals(kind(WordKind.WORD)))
 *             .filter(token -> token.text().equals(selected.text()))
 *             .map(token -> new FileRange(context.file(), token.range()))
 *             .toList()
 *             .reversed();
 * };
 * final LanguageFeatures features = LanguageFeatures.builder("words")
 *         .syntax(SYNTAX)
 *         .references(provider)
 *         .build();
 * try (AnalysisHost host = AnalysisHost.builder(features).build()) {
 *     final Analysis analysis = open(host, "mem:///references.words", "a bcd a");
 *     final FileId file = analysis.fileId(VfsPath.of("mem:///references.words"));
 *     return analysis.references(new FilePosition(file, 6), true, Cancellation.NONE).stream()
 *             .map(reference -> reference.range().start() + ".." + reference.range().end())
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
 * @see FileRange
 * @see References
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface ReferencesProvider {

    /**
     * Computes references at an inclusive caret offset.
     *
     * @param context the active request context
     * @param offset the current-text UTF-16 offset in {@code 0..context.text().length()}
     * @param includeDeclaration whether the provider includes the declaration among references
     * @return references in any order; empty when none applies
     * @throws NullPointerException if {@code context} is {@code null}
     */
    @NotNull
    List<FileRange> references(@NotNull final FeatureContext context,
                               @Range(from = 0, to = Integer.MAX_VALUE) final int offset,
                               final boolean includeDeclaration);

    /**
     * Computes references together with what the user should know about them.
     *
     * <p>The host asks here for a references request. The default wraps the places of {@link #references} without a
     * notice. An override adds one with {@link References#withNotice(String)} and finds the same places as
     * {@link #references}, which the host asks when it derives highlights.
     *
     * @param context the active request context
     * @param offset the current-text UTF-16 offset in {@code 0..context.text().length()}
     * @param includeDeclaration whether the provider includes the declaration among references
     * @return references in any order, possibly with a notice
     * @throws NullPointerException if {@code context} is {@code null}, or if {@link #references} returns {@code null}
     *                              or a list with a {@code null} element
     * @since 0.2.0
     */
    @NotNull
    @ApiStatus.Experimental
    default References find(@NotNull final FeatureContext context,
                            @Range(from = 0, to = Integer.MAX_VALUE) final int offset,
                            final boolean includeDeclaration) {
        return References.of(Objects.requireNonNull(
                this.references(context, offset, includeDeclaration), "references provider result"));
    }
}
