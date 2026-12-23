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

package de.splatgames.aether.nodes.ide.format;

import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Formats one complete current file snapshot.
 *
 * <p>A provider returns complete file text, not a fragment or edits. Returning {@code null} means that the file cannot
 * be formatted now, for example because syntax errors prevent a safe result. Returning the unchanged current text means
 * that it is already formatted. The host computes deterministic minimal line-aligned replacements.
 *
 * <h2>Range formatting</h2>
 * The default range implementation formats the complete file. The host keeps only diff hunks touching lines selected by
 * the requested range. An override likewise returns complete file text, with at least the selected lines formatted;
 * hunks crossing a range boundary remain whole.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=formatReplacements :
 * final FormattingProvider provider = (context, options) ->
 *         context.text().asString().replaceAll(" +", " ");
 * final LanguageFeatures features = LanguageFeatures.builder("words")
 *         .syntax(SYNTAX)
 *         .formatting(provider)
 *         .build();
 * try (AnalysisHost host = AnalysisHost.builder(features).build()) {
 *     final Analysis analysis = open(host, "mem:///format.words", "a  b\nc\n");
 *     final FileId file = analysis.fileId(VfsPath.of("mem:///format.words"));
 *     return analysis.format(file, null, FormattingOptions.defaults(), Cancellation.NONE).stream()
 *             .map(edit -> edit.range().start() + ".." + edit.range().end()
 *                     + " -> " + edit.newText().replace("\n", "\\n"))
 *             .toList();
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
 * @see FormattingOptions
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface FormattingProvider {

    /**
     * Formats the complete current file.
     *
     * @param context the active request context
     * @param options client formatting preferences
     * @return complete formatted file text, or {@code null} when formatting is unavailable for the current source
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    String format(@NotNull final FeatureContext context, @NotNull final FormattingOptions options);

    /**
     * Formats the lines touched by a current-file range while returning complete file text.
     *
     * <p>The default delegates to {@link #format(FeatureContext, FormattingOptions)}. The host filters the resulting
     * diff to hunks touching selected lines, so every formatting provider supports range requests without reflection or
     * a separate capability. A custom implementation may leave non-selected lines unchanged to reduce cross-boundary
     * hunks.
     *
     * @param context the active request context
     * @param range the half-open current-text range whose touched lines are selected
     * @param options client formatting preferences
     * @return complete formatted file text, or {@code null} when formatting is unavailable for the current source
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    default String formatRange(@NotNull final FeatureContext context, @NotNull final TextRange range,
                               @NotNull final FormattingOptions options) {
        return format(context, options);
    }
}
