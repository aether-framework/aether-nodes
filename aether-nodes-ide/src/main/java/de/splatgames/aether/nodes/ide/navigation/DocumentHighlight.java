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

import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Marks one occurrence of the symbol under the caret in the requested document.
 *
 * <p>The range is a half-open zero-based UTF-16 range in the current text of the file the highlight request names; a
 * highlight never refers to another file. The kind tells an editor whether the occurrence reads or writes the symbol,
 * or {@link DocumentHighlightKind#TEXT} when that is unknown. Instances are immutable and thread-safe; equality and
 * hashing use both components, and the hash never depends on identity.
 *
 * @param range the occurrence range in the requested document
 * @param kind the access classification of the occurrence
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentHighlightProvider
 */
public record DocumentHighlight(@NotNull TextRange range, @NotNull DocumentHighlightKind kind) {

    /**
     * Validates that both components are present.
     *
     * @throws NullPointerException if {@code range} or {@code kind} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public DocumentHighlight {
        Objects.requireNonNull(range, "range");
        Objects.requireNonNull(kind, "kind");
    }

    /**
     * Creates a textual highlight whose access is unknown.
     *
     * @param range the occurrence range in the requested document
     * @return a new highlight of kind {@link DocumentHighlightKind#TEXT}
     * @throws NullPointerException if {@code range} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static DocumentHighlight text(@NotNull final TextRange range) {
        return new DocumentHighlight(range, DocumentHighlightKind.TEXT);
    }

    /**
     * Compares range and kind component by component.
     *
     * @param object the value to compare
     * @return {@code true} when both components are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object object) {
        return this == object || (object instanceof DocumentHighlight other
                && this.range.equals(other.range)
                && this.kind == other.kind);
    }

    /**
     * Mixes both endpoints and the kind's ordinal, so that the hash is stable across runs.
     *
     * @return a deterministic component hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return ((this.range.start() * 0x9E3779B1) + this.range.end()) * 0x85EBCA6B + this.kind.ordinal();
    }

    /**
     * Returns a bounded description of the range and kind.
     *
     * @return the half-open range and kind name
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "DocumentHighlight[range=[" + this.range.start() + ", " + this.range.end() + "), kind=" + this.kind
                + ']';
    }
}
