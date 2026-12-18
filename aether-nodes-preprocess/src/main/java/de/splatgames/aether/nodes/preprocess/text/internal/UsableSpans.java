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

package de.splatgames.aether.nodes.preprocess.text.internal;

import de.splatgames.aether.nodes.preprocess.text.TemplateTextMacro;
import de.splatgames.aether.nodes.preprocess.text.TextMacro;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Validates optional macro provenance against the current source-map lineage before it is used.
 *
 * <p>A span itself carries only a lineage-local unit index. Looking up that index and checking bounds rejects stale or
 * out-of-range references. Template bodies additionally require exact authoritative text before any content is copied.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class UsableSpans {

    /**
     * Prevents construction of the stateless validator.
     */
    private UsableSpans() {
    }

    /**
     * Returns a macro definition span only when its unit is live and the span is in bounds.
     *
     * @param sources the current run's source map
     * @param macro the candidate macro
     * @return the usable definition span, or {@code null}
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static Span definition(@NotNull final SourceMap sources, @NotNull final TextMacro macro) {
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(macro, "macro");
        final Span definition = macro.definition();
        return isLiveAndInBounds(sources, definition) ? definition : null;
    }

    /**
     * Returns a template body span only when it is live, in bounds, and spells the authoritative body exactly.
     *
     * @param sources the current run's source map
     * @param macro the template whose optional body span is inspected
     * @return the usable exact body span, or {@code null}
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static Span body(@NotNull final SourceMap sources, @NotNull final TemplateTextMacro macro) {
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(macro, "macro");
        final Span body = macro.bodySpan();
        if (!isLiveAndInBounds(sources, body)) {
            return null;
        }
        final SourceUnit unit = sources.findUnit(Objects.requireNonNull(body, "body").unit());
        return unit != null && unit.text().regionEquals(body.start(), macro.body()) ? body : null;
    }

    /**
     * Reports whether an optional span names a live unit and lies completely within it.
     *
     * @param sources the current source map
     * @param span the optional candidate span
     * @return {@code true} only for a live, in-bounds span
     * @throws NullPointerException if {@code sources} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isLiveAndInBounds(@NotNull final SourceMap sources, @Nullable final Span span) {
        Objects.requireNonNull(sources, "sources");
        if (span == null) {
            return false;
        }
        final SourceUnit unit = sources.findUnit(span.unit());
        return unit != null && span.start() >= 0 && span.end() <= unit.length();
    }
}
