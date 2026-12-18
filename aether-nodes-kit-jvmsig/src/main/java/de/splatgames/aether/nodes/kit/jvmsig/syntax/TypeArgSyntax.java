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

package de.splatgames.aether.nodes.kit.jvmsig.syntax;

import de.splatgames.aether.nodes.kit.jvmsig.model.WildcardKind;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Represents an exact or wildcard generic type argument.
 *
 * <p>Ranges are half-open UTF-16 offsets and include annotations. Values are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SegmentSyntax#arguments()
 */
public sealed interface TypeArgSyntax permits TypeArgSyntax.Type, TypeArgSyntax.Wildcard {

    /**
     * Returns the inclusive argument start.
     *
     * @return a UTF-16 offset in the signature text
     */
    @Contract(pure = true)
    @Range(from = 0, to = Integer.MAX_VALUE)
    int start();

    /**
     * Returns the exclusive argument end.
     *
     * @return a UTF-16 offset no smaller than {@link #start()}
     */
    @Contract(pure = true)
    @Range(from = 0, to = Integer.MAX_VALUE)
    int end();

    /**
     * Represents an exact type argument.
     *
     * @param type the argument type, including any recovery placeholder
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Type(@NotNull TypeSyntax type) implements TypeArgSyntax {

        /**
         * Validates the retained type.
         *
         * @throws NullPointerException if {@code type} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Type {
            Objects.requireNonNull(type, "type");
        }

        /**
         * Returns the underlying type start.
         *
         * @return {@code type().start()}
         */
        @Override
        @Contract(pure = true)
        public int start() {
            return this.type.start();
        }

        /**
         * Returns the underlying type end.
         *
         * @return {@code type().end()}
         */
        @Override
        @Contract(pure = true)
        public int end() {
            return this.type.end();
        }

        /**
         * Returns a bounded exact-argument range rendering.
         *
         * @return text such as {@code TypeArgType[@5..11]}
         */
        @NotNull
        @Override
        @Contract(pure = true)
        public String toString() {
            return "TypeArgType[@" + this.start() + ".." + this.end() + "]";
        }
    }

    /**
     * Represents an unbounded, upper-bounded, or lower-bounded wildcard.
     *
     * @param kind the wildcard relationship
     * @param bound the bound, or {@code null} exactly for an unbounded wildcard
     * @param start the inclusive offset of {@code ?}
     * @param end the exclusive end of the bound or {@code ?}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Wildcard(@NotNull WildcardKind kind,
            @Nullable TypeSyntax bound,
            @Range(from = 0, to = Integer.MAX_VALUE) int start,
            @Range(from = 0, to = Integer.MAX_VALUE) int end) implements TypeArgSyntax {

        /**
         * Validates the relationship between kind, bound, and range.
         *
         * @throws NullPointerException if {@code kind} is {@code null}
         * @throws IllegalArgumentException if the range is invalid or bound presence does not match {@code kind}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Wildcard {
            Objects.requireNonNull(kind, "kind");
            if (start < 0 || end < start) {
                throw new IllegalArgumentException("invalid wildcard range [" + start + ", " + end + ")");
            }
            if ((kind == WildcardKind.UNBOUNDED) != (bound == null)) {
                throw new IllegalArgumentException("only an unbounded wildcard has no bound");
            }
        }

        /**
         * Returns a bounded wildcard-kind and range rendering.
         *
         * @return text such as {@code Wildcard[SUPER@4..15]}
         */
        @NotNull
        @Override
        @Contract(pure = true)
        public String toString() {
            return "Wildcard[" + this.kind + "@" + this.start + ".." + this.end + "]";
        }
    }
}
