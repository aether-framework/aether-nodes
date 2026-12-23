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

package de.splatgames.aether.nodes.examples.conf.ide;

import de.splatgames.aether.nodes.examples.conf.ConfViews;
import de.splatgames.aether.nodes.ide.FeatureContext;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.hints.InlayHint;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Shows what a value with macros becomes.
 *
 * <p>Behind {@code port = ${PORT}} an editor shows {@code = 8080}. An entry in an inactive branch has no value and so
 * no hint.
 *
 * <h2>Thread safety</h2>
 * The class is stateless and safe for concurrent requests.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ConfInlayHints {

    /**
     * Prevents construction of the stateless provider.
     */
    private ConfInlayHints() {
    }

    // @formatter:off
    // @start region="confInlayHints"
    /**
     * Returns one hint for each visible value that a macro changes.
     *
     * @param context the active request context
     * @param range the part of the file that the editor shows
     * @return the hints in source order
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Unmodifiable
    static List<InlayHint> values(@NotNull final FeatureContext context,
                                  @NotNull final TextRange range) {
        Objects.requireNonNull(range, "range");
        final List<InlayHint> hints = new ArrayList<>();
        for (final ConfViews.Item item : ConfServer.activeItems(context)) {
            context.cancellation().checkCancelled();
            final SyntaxToken value = item instanceof final ConfViews.Entry entry
                    ? entry.value() : null;
            final FileRange written = value == null ? null : context.locate(value.span());
            if (written != null && written.file().equals(context.file())
                    && range.contains(written.range())
                    && !context.text().slice(written.range()).equals(value.text())) {
                hints.add(InlayHint.of(written.range().end(), "= " + value.text())
                        .withPadding(true, false));
            }
        }
        return List.copyOf(hints);
    }
    // @end
    // @formatter:on
}
