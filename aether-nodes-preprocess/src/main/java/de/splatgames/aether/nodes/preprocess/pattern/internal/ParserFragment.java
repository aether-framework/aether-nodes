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

package de.splatgames.aether.nodes.preprocess.pattern.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.preprocess.pattern.Fragment;
import de.splatgames.aether.nodes.preprocess.pattern.FragmentParser;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Adapts a significant-token-count parser to the raw token indices used by pattern matching.
 *
 * <p>Each call creates a lightweight range window with a synthetic EOF, preserving trivia and flags for parser use.
 * Identity equality intentionally preserves callback identity. The adapter is thread-safe when its parser is
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ParserFragment implements Fragment {

    /**
     * Stores the diagnostic and display name.
     */
    @NotNull
    private final String name;

    /**
     * Stores the language parser callback.
     */
    @NotNull
    private final FragmentParser parser;

    /**
     * Creates a named parser fragment.
     *
     * @param name the non-empty fragment name
     * @param parser the parser callback
     * @throws NullPointerException if {@code name} or {@code parser} is {@code null}
     * @throws IllegalArgumentException if {@code name} is empty
     */
    public ParserFragment(@NotNull final String name, @NotNull final FragmentParser parser) {
        this.name = Objects.requireNonNull(name, "name");
        this.parser = Objects.requireNonNull(parser, "parser");
        if (name.isEmpty()) {
            throw new IllegalArgumentException("fragment name must not be empty");
        }
    }

    /**
     * Returns the configured fragment name.
     *
     * @return the non-empty name
     */
    @NotNull
    @Override
    public String name() {
        return this.name;
    }

    /**
     * Parses a bounded window and maps the consumed significant-token count back to a raw exclusive index.
     *
     * @param tokens the invocation token input
     * @param start the inclusive significant-token index
     * @param end the exclusive enclosing-group boundary
     * @param cancellation the cancellation token passed to the parser
     * @return the exclusive original-input index, or {@link Fragment#NO_MATCH}
     * @throws NullPointerException if {@code tokens} or {@code cancellation} is {@code null}
     * @throws IllegalStateException if the parser returns less than {@code -1} or more than the available significant
     *         token count
     */
    @Override
    public int match(@NotNull final TokenInput tokens,
            final int start,
            final int end,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(tokens, "tokens");
        Objects.requireNonNull(cancellation, "cancellation");
        Objects.checkFromToIndex(start, end, tokens.size() - 1);
        final int consumed = this.parser.parse(new WindowInput(tokens, start, end), cancellation);
        if (consumed == Fragment.NO_MATCH || consumed == 0) {
            return Fragment.NO_MATCH;
        }
        if (consumed < Fragment.NO_MATCH) {
            throw new IllegalStateException(
                    "fragment " + this.name + " returned invalid significant-token count " + consumed);
        }
        int seen = 0;
        for (int index = start; index < end; index++) {
            if (!tokens.kind(index).isTrivia()) {
                seen++;
                if (seen == consumed) {
                    return index + 1;
                }
            }
        }
        throw new IllegalStateException(
                "fragment " + this.name + " returned " + consumed
                        + " significant tokens for a window containing " + seen);
    }

    /**
     * Returns a bounded name-only description without exposing the callback class.
     *
     * @return {@code Fragment[<name>]}
     */
    @NotNull
    @Override
    public String toString() {
        return "Fragment[" + bounded(this.name) + ']';
    }

    /**
     * Bounds a display name without splitting a surrogate pair.
     *
     * @param value the fragment name
     * @return the original name or a 64-unit prefix followed by an ellipsis
     */
    @NotNull
    private static String bounded(@NotNull final String value) {
        if (value.length() <= 64) {
            return value;
        }
        int end = 64;
        if (Character.isHighSurrogate(value.charAt(end - 1)) && Character.isLowSurrogate(value.charAt(end))) {
            end--;
        }
        return value.substring(0, end) + "…";
    }
}
