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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Carries hover text together with the markup syntax used to present it.
 *
 * <p>An empty value is valid and denotes empty rendered content. The bounded {@link #toString()} includes only the kind
 * and UTF-16 length, never the possibly large or sensitive content.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param kind how a client interprets the value
 * @param value the complete markup source; may be empty
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Hover
 */
public record Markup(@NotNull MarkupKind kind, @NotNull String value) {

    /**
     * Validates the markup components.
     *
     * @throws NullPointerException if {@code kind} or {@code value} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Markup {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(value, "value");
    }

    /**
     * Creates plain text markup.
     *
     * @param value the complete plain text; may be empty
     * @return a new plain text markup value
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static Markup plaintext(@NotNull final String value) {
        return new Markup(MarkupKind.PLAINTEXT, Objects.requireNonNull(value, "value"));
    }

    /**
     * Creates Markdown markup.
     *
     * @param value the complete Markdown source; may be empty
     * @return a new Markdown markup value
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static Markup markdown(@NotNull final String value) {
        return new Markup(MarkupKind.MARKDOWN, Objects.requireNonNull(value, "value"));
    }

    /**
     * Compares the stable kind and markup source.
     *
     * @param object the value to compare
     * @return whether both markup values have equal components
     */
    @Override
    public boolean equals(@Nullable final Object object) {
        return object instanceof Markup other
                && this.kind == other.kind
                && this.value.equals(other.value);
    }

    /**
     * Hashes the frozen kind ordinal and markup source deterministically.
     *
     * @return the deterministic component hash
     */
    @Override
    public int hashCode() {
        return 31 * this.kind.ordinal() + this.value.hashCode();
    }

    /**
     * Returns a bounded summary that omits the markup source.
     *
     * @return the kind and UTF-16 character count
     */
    @NotNull
    @Override
    public String toString() {
        return "Markup[" + this.kind + ", " + this.value.length() + " chars]";
    }
}
