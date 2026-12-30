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

package de.splatgames.aether.nodes.ide.highlight;

import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Names the parts of a file that get no colour from the token classifier.
 *
 * <p>A {@link TokenClassifier} sees only the kind of a token, so it colours a token the same way everywhere. A filter
 * registered next to it, with
 * {@link de.splatgames.aether.nodes.ide.LanguageFeatures.Builder#highlighting(TokenClassifier, HighlightFilter)}, sees
 * the whole file and can take single places out: a raw block in another language, or a branch that a condition switches
 * off.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=highlightFilter :
 * final HighlightFilter nestedBlocks = (context, range) -> context.syntax().tree().root().children().stream()
 *         .flatMap(block -> block.children().stream())
 *         .map(SyntaxNode::range)
 *         .toList();
 * final LanguageFeatures features = LanguageFeatures.builder("blocks")
 *         .syntax(SYNTAX)
 *         .highlighting(classifier, nestedBlocks)
 *         .build();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Effect</h2>
 * <ul>
 *     <li>A token or a piece of trivia, such as a comment, that shares at least one character with a returned range
 *     gets no syntactic colour. It is left out whole and never cut, because the remaining half would show where the
 *     range begins. The classifier is not asked for it.</li>
 *     <li>A piece that only touches a range keeps its colour. An empty range has no effect.</li>
 *     <li>Tokens of a {@link HighlightProvider} are not filtered. The language emits those itself and leaves out what
 *     it does not want.</li>
 * </ul>
 *
 * <h2>Contract</h2>
 * The host calls the filter once for each highlight request, after the semantic provider, and not at all for an empty
 * range. The call follows the rules for request providers: it runs on the request thread with an open snapshot, polls
 * {@link FeatureContext#cancellation()} during proportional work and does not keep the context. Implementations must
 * be thread-safe. The answer for a place must not depend on the requested range, or an editor that asks for the
 * visible part gets other colours than one that asks for the whole file.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see TokenClassifier
 */
@ApiStatus.Experimental
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface HighlightFilter {

    /**
     * Returns the ranges of a file that get no syntactic colour.
     *
     * <p>The requested range is an opportunity to do less work. It completely contains every token that the answer can
     * affect, so it is often wider than what the editor asked for. Ranges outside it are allowed and have no effect.
     *
     * @param context the active per-request feature context
     * @param range the half-open range the answer is needed for, or {@code null} for the whole file
     * @return ranges inside the text in any order, which may overlap or be empty; a {@code null} list, a {@code null}
     *         element or a range that ends beyond the text fails the highlight request
     */
    @NotNull
    List<TextRange> uncoloured(@NotNull final FeatureContext context, @Nullable final TextRange range);
}
