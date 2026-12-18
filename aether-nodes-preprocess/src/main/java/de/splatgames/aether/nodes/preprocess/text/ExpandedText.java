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

package de.splatgames.aether.nodes.preprocess.text;

import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Pairs text expanded by a callback with the source span that represents it.
 *
 * <p>The span is exact when expansion creates a source unit or changes nothing. Under no-provenance processing it is
 * the original input range and can have a different length than the text. Instances are immutable and thread-safe.
 *
 * @param text the expanded text
 * @param span the exact expansion span or documented input anchor
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TextDirectiveContext#expand(Span, java.util.Set)
 */
public record ExpandedText(@NotNull String text, @NotNull Span span) {

    /**
     * Validates both components.
     *
     * @param text the expanded text
     * @param span the representing span
     * @throws NullPointerException if a component is {@code null}
     */
    public ExpandedText(@NotNull final String text, @NotNull final Span span) {
        this.text = Objects.requireNonNull(text, "text");
        this.span = Objects.requireNonNull(span, "span");
    }

    /**
     * Returns a bounded summary without dumping expanded text.
     *
     * @return the UTF-16 length and source span
     */
    @NotNull
    @Override
    public String toString() {
        return "ExpandedText[" + this.text.length() + " chars, span=" + this.span + ']';
    }
}
