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

package de.splatgames.aether.nodes.ide.highlight;

import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Classifies syntax token and trivia kinds for the syntactic highlighting layer.
 *
 * <p>The analysis host calls a classifier for every token and trivia piece intersecting a requested range. Implementors
 * return {@code null} for unclassified kinds, including kinds from another registry. Classification must be pure, fast
 * and thread-safe. A returned custom kind must be present in the language's {@link HighlightLegend}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HighlightProvider
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface TokenClassifier {

    /**
     * Classifies one syntax kind.
     *
     * @param kind the token or trivia kind supplied by the host
     * @return the highlight kind, or {@code null} when the syntax kind is unclassified
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @Nullable
    HighlightKind classify(@NotNull final SyntaxKind kind);

    /**
     * Starts a reusable exact-kind classifier builder.
     *
     * @return a new builder confined to the calling thread
     */
    @NotNull
    @Contract("-> new")
    static Builder builder() {
        return new ClassifierBuilder();
    }

    /**
     * Builds an immutable exact-kind classifier.
     *
     * <p>Mappings are applied in call order. A later mapping of the same syntax kind replaces the earlier value. A
     * builder remains reusable after {@link #build()} and later changes do not affect an already built classifier.
     * Builders are confined to one thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.NonExtendable
    interface Builder {

        /**
         * Maps every member of a kind set in ascending id order.
         *
         * @param kinds the syntax kinds to map
         * @param highlight the highlight kind assigned to each member
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Contract(value = "_, _ -> this", mutates = "this")
        Builder map(@NotNull final KindSet kinds, @NotNull final HighlightKind highlight);

        /**
         * Maps one exact syntax kind.
         *
         * @param kind the syntax kind to map
         * @param highlight the highlight kind assigned to it
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Contract(value = "_, _ -> this", mutates = "this")
        Builder map(@NotNull final SyntaxKind kind, @NotNull final HighlightKind highlight);

        /**
         * Captures the current mappings in an immutable classifier.
         *
         * @return a new classifier unaffected by later builder calls
         */
        @NotNull
        @CheckReturnValue
        @Contract("-> new")
        TokenClassifier build();
    }
}
