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

package de.splatgames.aether.nodes.analysis.unify;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Describes the value outcome of one atomic structural-unification attempt.
 *
 * <p>{@link Unified} denotes committed table changes. Every other variant denotes a failure whose changes have been
 * rolled back. {@link Mismatch} distinguishes the innermost conflicting terms from the outer operands after applying
 * bindings visible at the conflict. {@link InfiniteType} carries the variable in the language's type representation so
 * the same printer can render both components. {@link TooLarge} reports the configured work bound without throwing.
 *
 * <p>Results have structural equality. They are immutable and thread-safe when values of {@code T} are immutable and
 * thread-safe. Comparison, hashing and rendering of user values retain the cost and stack behaviour of {@code T}.
 *
 * @param <T> the language's type representation
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Unifier#unify(Object, Object)
 */
public sealed interface UnifyResult<T>
        permits UnifyResult.Unified, UnifyResult.Mismatch, UnifyResult.InfiniteType, UnifyResult.TooLarge {

    /**
     * Tests whether unification succeeded and committed its changes.
     *
     * @return {@code true} only for {@link Unified}
     */
    default boolean isUnified() {
        return this instanceof Unified<?>;
    }

    /**
     * Indicates successful unification.
     *
     * <p>All instances compare equal regardless of their type argument.
     *
     * @param <T> the language's type representation
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Unified<T>() implements UnifyResult<T> {
    }

    /**
     * Captures the first left-to-right structural conflict and its outer context.
     *
     * @param <T> the language's type representation
     * @param expected the resolved innermost expected term
     * @param found the resolved innermost found term
     * @param outerExpected the resolved outer expected operand
     * @param outerFound the resolved outer found operand
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Mismatch<T>(@NotNull T expected, @NotNull T found, @NotNull T outerExpected,
                       @NotNull T outerFound) implements UnifyResult<T> {

        /**
         * Validates that every reported operand is available to diagnostics.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Mismatch {
            Objects.requireNonNull(expected, "expected");
            Objects.requireNonNull(found, "found");
            Objects.requireNonNull(outerExpected, "outerExpected");
            Objects.requireNonNull(outerFound, "outerFound");
        }
    }

    /**
     * Captures an attempted binding that would make a type contain itself.
     *
     * @param <T> the language's type representation
     * @param variable the canonical inference variable represented as a language type
     * @param type the resolved structural type that contains the variable
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record InfiniteType<T>(@NotNull T variable, @NotNull T type) implements UnifyResult<T> {

        /**
         * Validates that both reportable terms are present.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public InfiniteType {
            Objects.requireNonNull(variable, "variable");
            Objects.requireNonNull(type, "type");
        }
    }

    /**
     * Indicates that an attempt exhausted its deterministic node budget.
     *
     * @param <T> the language's type representation
     * @param limit the positive configured maximum number of work units
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record TooLarge<T>(@Range(from = 1, to = Integer.MAX_VALUE) int limit) implements UnifyResult<T> {

        /**
         * Validates that the reported limit can bound at least one unit of work.
         *
         * @throws IllegalArgumentException if {@code limit} is less than one
         */
        @SuppressWarnings("RequireJavadocComplete")
        public TooLarge {
            if (limit < 1) {
                throw new IllegalArgumentException("limit must be positive: " + limit);
            }
        }
    }
}
