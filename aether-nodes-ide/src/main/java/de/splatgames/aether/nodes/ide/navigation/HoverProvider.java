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
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

/**
 * Computes hover information for one offset in a current file snapshot.
 *
 * <p>The host validates the offset in {@code 0..context.text().length()} before invocation. Returning {@code null}
 * means that no hover applies. A non-null hover may describe any valid current-file range and remains valid after the
 * provider call ends.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=hoverAtOffset :
 * final HoverProvider provider = (context, offset) -> {
 *     final SyntaxToken word = wordAt(context, offset);
 *     return word == null ? null : new Hover(
 *             word.range(), Markup.plaintext("word " + word.text()));
 * };
 * final LanguageFeatures features = LanguageFeatures.builder("words")
 *         .syntax(SYNTAX)
 *         .hover(provider)
 *         .build();
 * try (AnalysisHost host = AnalysisHost.builder(features).build()) {
 *     final Analysis analysis = open(host, "mem:///hover.words", "a bcd a");
 *     final FileId file = analysis.fileId(VfsPath.of("mem:///hover.words"));
 *     final Hover hover = analysis.hover(new FilePosition(file, 2), Cancellation.NONE);
 *     return hover.range().start() + ".." + hover.range().end()
 *             + " " + hover.contents().value();
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety and lifetime</h2>
 * Implementations must be thread-safe because several requests may invoke one provider concurrently. A language server
 * makes a call up to four times for one request when changes interrupt it. A call runs on the request thread
 * under an open snapshot. Implementations poll {@link FeatureContext#cancellation()} during work proportional to input
 * and retain neither the context nor mutable inputs reachable from the result.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Hover
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface HoverProvider {

    /**
     * Computes hover information at an inclusive caret offset.
     *
     * @param context the active request context
     * @param offset the current-text UTF-16 offset in {@code 0..context.text().length()}
     * @return hover information, or {@code null} when none applies
     * @throws NullPointerException if {@code context} is {@code null}
     */
    @Nullable
    Hover hover(@NotNull final FeatureContext context,
                @Range(from = 0, to = Integer.MAX_VALUE) final int offset);
}
