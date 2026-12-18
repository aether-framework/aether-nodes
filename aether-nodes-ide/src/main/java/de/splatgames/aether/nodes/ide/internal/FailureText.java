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

package de.splatgames.aether.nodes.ide.internal;

import de.splatgames.aether.nodes.pipeline.query.QueryException;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.IdentityHashMap;
import java.util.Objects;

/**
 * Produces deterministic one-line bounded exception text for provider-failure diagnostics.
 *
 * <p>Query wrappers are skipped in favor of their deepest non-query cause when available, keeping incremental query
 * frames out of language-facing messages. Carriage-return and line-feed sequences become one space. The result is at
 * most 200 UTF-16 units and never cuts a surrogate pair.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class FailureText {

    /**
     * Maximum result length including the truncation marker.
     */
    private static final int MAX_LENGTH = 200;

    /**
     * Prevents construction of the static helper.
     */
    private FailureText() {
        throw new AssertionError("no instances");
    }

    /**
     * Renders one provider or query failure.
     *
     * @param failure the failure to render
     * @return a one-line class name and optional message of at most 200 UTF-16 units
     * @throws NullPointerException if {@code failure} is {@code null}
     */
    @NotNull
    public static String of(@NotNull final Throwable failure) {
        Objects.requireNonNull(failure, "failure");
        final Throwable rendered = selectFailure(failure);
        final String message = rendered.getMessage();
        final String raw = rendered.getClass().getName() + (message == null ? "" : ": " + message);
        final String oneLine = oneLine(raw);
        if (oneLine.length() <= MAX_LENGTH) {
            return oneLine;
        }
        int prefixLength = MAX_LENGTH - 3;
        if (Character.isHighSurrogate(oneLine.charAt(prefixLength - 1))
                && Character.isLowSurrogate(oneLine.charAt(prefixLength))) {
            prefixLength--;
        }
        return oneLine.substring(0, prefixLength) + "...";
    }

    /**
     * Selects the deepest non-query cause when the boundary failure is a query exception.
     *
     * @param failure the boundary failure
     * @return the failure whose class and message are useful to a language author
     */
    @NotNull
    private static Throwable selectFailure(@NotNull final Throwable failure) {
        if (!(failure instanceof QueryException)) {
            return failure;
        }
        final IdentityHashMap<Throwable, Boolean> seen = new IdentityHashMap<>();
        Throwable current = failure;
        Throwable selected = failure;
        while (current != null && seen.put(current, Boolean.TRUE) == null) {
            if (!(current instanceof QueryException)) {
                selected = current;
            }
            current = current.getCause();
        }
        return selected;
    }

    /**
     * Replaces every CR, LF and CRLF sequence with one ordinary space.
     *
     * @param text the raw class-and-message text
     * @return the one-line replacement
     */
    @NotNull
    private static String oneLine(@NotNull final String text) {
        final StringBuilder result = new StringBuilder(text.length());
        for (int index = 0; index < text.length(); index++) {
            final char character = text.charAt(index);
            if (character == '\r') {
                result.append(' ');
                if (index + 1 < text.length() && text.charAt(index + 1) == '\n') {
                    index++;
                }
            } else if (character == '\n') {
                result.append(' ');
            } else {
                result.append(character);
            }
        }
        return result.toString();
    }
}
