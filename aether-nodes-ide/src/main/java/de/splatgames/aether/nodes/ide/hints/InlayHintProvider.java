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
package de.splatgames.aether.nodes.ide.hints;

import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.navigation.Markup;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Offers texts that an editor shows between the characters of a file.
 *
 * <h2>Example</h2>
 * The provider starts at the first visible token and stops behind the last one. The tooltip is computed when the user
 * points at a hint.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=inlayHintProvider :
 * final InlayHintProvider provider = new InlayHintProvider() {
 *     @NotNull
 *     @Override
 *     public List<InlayHint> hints(@NotNull final FeatureContext context,
 *                                  @NotNull final TextRange range) {
 *         final TokenAtOffset first = context.syntax().tree().root().tokenAtOffset(range.start());
 *         SyntaxToken token = first.left() != null ? first.left() : first.right();
 *         final List<InlayHint> hints = new ArrayList<>();
 *         while (token != null && token.range().start() <= range.end()) {
 *             context.cancellation().checkCancelled();
 *             if (!token.text().isBlank()) {
 *                 hints.add(InlayHint.of(token.range().end(), "(" + token.text().length() + ")")
 *                         .withData(Integer.toString(token.range().start())));
 *             }
 *             token = token.nextToken();
 *         }
 *         return hints;
 *     }
 *
 *     @Nullable
 *     @Override
 *     public Markup resolve(@NotNull final FeatureContext context, @NotNull final String data) {
 *         final SyntaxToken token = context.syntax().tree().root()
 *                 .tokenAtOffset(Integer.parseInt(data)).right();
 *         final long uses = NavigationSnippets.words(context).stream()
 *                 .filter(word -> word.text().equals(token.text())).count();
 *         return Markup.plaintext("used " + uses + " times");
 *     }
 * };
 * final LanguageFeatures features = LanguageFeatures.builder("words")
 *         .syntax(NavigationSnippets.SYNTAX).inlayHints(provider).build();
 * }
 * <!-- @formatter:on -->
 * A language without costly tooltips registers a lambda.
 *
 * <h2>What the range means</h2>
 * An editor asks for the part of a file that it is about to show, and asks again while the user scrolls. The host drops
 * every hint in front of or behind this part, so a provider that ignores the range is right but slow. A hint exactly at
 * the start or the end of the range belongs to it.
 *
 * <p>Whether a place has a hint must not depend on the range. Otherwise a hint comes and goes while the user scrolls.
 *
 * <h2>What the host guarantees</h2>
 * Hints are sorted by their offset. Several hints at one offset stay in the order of the provider, which is the order
 * on the screen, and equal ones count once. A {@code null} list, a {@code null} element and an offset behind the end of
 * the text are mistakes of the provider and fail the request, also when the hint lies outside of the range.
 *
 * <p>An editor has no position between the two characters of a CR LF line break or of a surrogate pair. A hint there
 * moves in front of both. When such a pair follows the visible part, the range reaches one character into it.
 *
 * <h2>Settings</h2>
 * A language that lets the user switch off a kind of hint reads its setting with {@link FeatureContext#settings()}.
 * After a change of the settings a language server asks the editor to load the hints again.
 *
 * <h2>Thread safety and lifetime</h2>
 * Implementations must be thread-safe because several requests may invoke one provider concurrently. A call runs on the
 * request thread under an open snapshot and must not block. Implementations poll {@link FeatureContext#cancellation()}
 * during work proportional to input and do not keep the context.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see de.splatgames.aether.nodes.ide.LanguageFeatures.Builder#inlayHints(InlayHintProvider)
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface InlayHintProvider {

    /**
     * Largest number of hints in one answer. Of more hints in the range the first ones are kept.
     */
    int MAX_HINTS = 10_000;

    /**
     * Computes the hints for a part of the file.
     *
     * <p>The work should grow with the range and not with the file: start at the range, and do not walk the tree from
     * its root to its end. A key press cancels the request and starts the next one.
     *
     * @param context the active request context
     * @param range the part that the editor is about to show; the whole text when nothing narrower was asked for
     * @return the hints in any order, possibly none; only those within the range are used
     */
    @NotNull
    List<InlayHint> hints(@NotNull final FeatureContext context, @NotNull final TextRange range);

    /**
     * Computes the tooltip of one hint when the user points at it.
     *
     * <p>A language server calls this only while the file has exactly the text that the hint was made for, so the data
     * may hold an offset of this file. Other files may have changed since. The data comes from the editor: a value that
     * makes no sense gives {@code null}.
     *
     * @param context the active request context
     * @param data the {@linkplain InlayHint#data() data} of the hint
     * @return the tooltip, or {@code null} for none; the default has none
     */
    @Nullable
    default Markup resolve(@NotNull final FeatureContext context, @NotNull final String data) {
        return null;
    }
}
