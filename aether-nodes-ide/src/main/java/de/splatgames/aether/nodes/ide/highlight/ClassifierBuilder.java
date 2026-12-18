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
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Keeps the mutable classifier implementation beside its interface without publishing another API type.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ClassifierBuilder implements TokenClassifier.Builder {

    /**
     * Mutable mappings in deterministic registration order.
     */
    @NotNull
    private final Map<SyntaxKind, HighlightKind> mappings = new LinkedHashMap<>();

    /**
     * Creates an empty reusable builder.
     */
    ClassifierBuilder() {
    }

    /**
     * Maps a set by its stable ascending-id list.
     *
     * @param kinds the kinds to map
     * @param highlight the assigned highlight kind
     * @return this builder
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public TokenClassifier.Builder map(@NotNull final KindSet kinds, @NotNull final HighlightKind highlight) {
        Objects.requireNonNull(kinds, "kinds");
        Objects.requireNonNull(highlight, "highlight");
        for (final SyntaxKind kind : kinds.toList()) {
            this.mappings.put(kind, highlight);
        }
        return this;
    }

    /**
     * Maps one identity-equal syntax kind.
     *
     * @param kind the kind to map
     * @param highlight the assigned highlight kind
     * @return this builder
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public TokenClassifier.Builder map(@NotNull final SyntaxKind kind, @NotNull final HighlightKind highlight) {
        this.mappings.put(Objects.requireNonNull(kind, "kind"), Objects.requireNonNull(highlight, "highlight"));
        return this;
    }

    /**
     * Captures an immutable classifier snapshot.
     *
     * @return a new exact-kind classifier
     */
    @NotNull
    @Override
    public TokenClassifier build() {
        return new MappedClassifier(Map.copyOf(this.mappings));
    }

    /**
     * Performs immutable identity-kind lookup without registry assumptions.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MappedClassifier implements TokenClassifier {

        /**
         * Captured exact-kind mappings.
         */
        @NotNull
        private final Map<SyntaxKind, HighlightKind> mappings;

        /**
         * Captures one immutable mapping.
         *
         * @param mappings the immutable exact-kind map
         */
        private MappedClassifier(@NotNull final Map<SyntaxKind, HighlightKind> mappings) {
            this.mappings = mappings;
        }

        /**
         * Looks up one exact syntax kind.
         *
         * @param kind the token or trivia kind
         * @return the mapped highlight kind, or {@code null}
         * @throws NullPointerException if {@code kind} is {@code null}
         */
        @Nullable
        @Override
        public HighlightKind classify(@NotNull final SyntaxKind kind) {
            return this.mappings.get(Objects.requireNonNull(kind, "kind"));
        }

        /**
         * Returns a bounded classifier summary.
         *
         * @return the number of exact-kind mappings
         */
        @NotNull
        @Override
        public String toString() {
            return "TokenClassifier[" + this.mappings.size() + " kinds]";
        }
    }
}
