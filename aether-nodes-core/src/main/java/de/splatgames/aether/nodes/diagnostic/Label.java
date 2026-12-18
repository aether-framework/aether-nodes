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

package de.splatgames.aether.nodes.diagnostic;

import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.source.Span;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Associates a source span with primary or supporting diagnostic text.
 *
 * <p>The first primary label anchors its containing diagnostic. A primary label may omit its own message; a secondary
 * label is created through factories that require one. Instances are immutable and thread-safe.
 *
 * @param span the exact source span
 * @param message optional text shown beside the span
 * @param style whether the location is primary or supporting
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Diagnostic#anchor()
 */
public record Label(@NotNull Span span, @Nullable Message message, @NotNull LabelStyle style) {

    /**
     * Rejects null span and style components.
     *
     * @throws NullPointerException if {@code span} or {@code style} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Label {
        Objects.requireNonNull(span, "span");
        Objects.requireNonNull(style, "style");
    }

    /**
     * Creates an unlabeled primary location.
     *
     * @param span the anchor candidate
     * @return a new primary label without text
     * @throws NullPointerException if {@code span} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static Label primary(@NotNull final Span span) {
        return new Label(span, null, LabelStyle.PRIMARY);
    }

    /**
     * Creates a primary location with literal text.
     *
     * @param span the anchor candidate
     * @param message the exact label text
     * @return a new primary label
     * @throws NullPointerException if {@code span} or {@code message} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static Label primary(@NotNull final Span span, @NotNull final String message) {
        Objects.requireNonNull(message, "message");
        return primary(span, Message.text(message));
    }

    /**
     * Creates a primary location with structured text.
     *
     * @param span the anchor candidate
     * @param message the structured label text
     * @return a new primary label
     * @throws NullPointerException if {@code span} or {@code message} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static Label primary(@NotNull final Span span, @NotNull final Message message) {
        return new Label(span, Objects.requireNonNull(message, "message"), LabelStyle.PRIMARY);
    }

    /**
     * Creates a supporting location with literal text.
     *
     * @param span the supporting span
     * @param message the exact label text
     * @return a new secondary label
     * @throws NullPointerException if {@code span} or {@code message} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static Label secondary(@NotNull final Span span, @NotNull final String message) {
        Objects.requireNonNull(message, "message");
        return secondary(span, Message.text(message));
    }

    /**
     * Creates a supporting location with structured text.
     *
     * @param span the supporting span
     * @param message the structured label text
     * @return a new secondary label
     * @throws NullPointerException if {@code span} or {@code message} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static Label secondary(@NotNull final Span span, @NotNull final Message message) {
        return new Label(span, Objects.requireNonNull(message, "message"), LabelStyle.SECONDARY);
    }

    /**
     * Reports whether this label can anchor a diagnostic.
     *
     * @return {@code true} for {@link LabelStyle#PRIMARY}
     */
    @Contract(pure = true)
    public boolean isPrimary() {
        return this.style == LabelStyle.PRIMARY;
    }
}
