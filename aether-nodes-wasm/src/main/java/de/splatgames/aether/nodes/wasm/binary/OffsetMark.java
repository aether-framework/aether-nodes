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

package de.splatgames.aether.nodes.wasm.binary;

import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Associates a source span with a byte offset inside one encoded function body.
 *
 * <p>The offset is relative to the first byte after the body's size LEB, which is the start of its locals vector.
 * Several marks may have the same offset; their list order determines which one is considered latest. Values are
 * immutable and thread-safe.
 *
 * @param bodyOffset the non-negative offset from the start of the locals vector
 * @param span the source span associated with that byte position
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record OffsetMark(@Range(from = 0, to = Integer.MAX_VALUE) int bodyOffset,
        @NotNull Span span) {

    /**
     * Validates the non-negative body-relative offset and required source span.
     *
     * @throws NullPointerException if {@code span} is {@code null}
     * @throws IllegalArgumentException if {@code bodyOffset} is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public OffsetMark {
        if (bodyOffset < 0) {
            throw new IllegalArgumentException("body offset must not be negative: " + bodyOffset);
        }
        Objects.requireNonNull(span, "span");
    }
}
