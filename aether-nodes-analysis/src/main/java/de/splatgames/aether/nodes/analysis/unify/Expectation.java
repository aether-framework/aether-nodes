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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Selects inference mode or checking mode for a bidirectional type operation.
 *
 * <p>{@link Infer} asks language code to derive a type from the expression. {@link Check} supplies an expected type;
 * language code normally infers the expression and passes that result to {@link Unifier#unify(Object, Object)}. Because
 * the unifier visits terms left to right, check mode reports the innermost conflicting term while retaining the outer
 * expected and found operands.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=analysisExpectation :
 * final Expectation<String> expectation = checking ? Expectation.check("Int") : Expectation.infer();
 * final String answer = switch (expectation) {
 *     case Expectation.Infer<String> ignored -> "infer";
 *     case Expectation.Check<String>(final String expected) -> "check " + expected;
 * };
 * }
 * <!-- @formatter:on -->
 *
 * <p>Expectations have structural equality. They are immutable and thread-safe when checked values are immutable and
 * thread-safe.
 *
 * @param <T> the language's type representation
 * @author Erik Pförtner
 * @since 0.1.0
 * @see UnifyResult
 */
public sealed interface Expectation<T> permits Expectation.Infer, Expectation.Check {

    /**
     * Creates an inference-mode expectation.
     *
     * @param <T> the language's type representation
     * @return a new inference marker equal to every other inference marker
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    static <T> Expectation<T> infer() {
        return new Infer<>();
    }

    /**
     * Creates a checking-mode expectation.
     *
     * @param <T> the language's type representation
     * @param expected the type against which an inferred expression is checked
     * @return a new expectation carrying {@code expected}
     * @throws NullPointerException if {@code expected} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static <T> Expectation<T> check(@NotNull final T expected) {
        return new Check<>(Objects.requireNonNull(expected, "expected"));
    }

    /**
     * Requests that the surrounding language operation infer its result type.
     *
     * @param <T> the language's type representation
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Infer<T>() implements Expectation<T> {
    }

    /**
     * Requests that the surrounding language operation check against a supplied type.
     *
     * @param <T> the language's type representation
     * @param expected the non-null expected type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Check<T>(@NotNull T expected) implements Expectation<T> {

        /**
         * Validates that checking mode has an expected type.
         *
         * @throws NullPointerException if {@code expected} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Check {
            Objects.requireNonNull(expected, "expected");
        }
    }
}
