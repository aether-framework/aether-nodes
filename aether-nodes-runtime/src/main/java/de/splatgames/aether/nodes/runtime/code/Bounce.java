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

package de.splatgames.aether.nodes.runtime.code;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Represents either a completed trampoline value or one deferred computation step.
 *
 * <p>The permitted set is closed forever. {@link Done} may carry {@code null}; {@link More} always carries a non-null
 * step. Record equality and hashing follow their components. In particular, two {@code More} values compare steps using
 * the step implementation's equality, which is identity equality for ordinary lambdas.
 *
 * @param <T> the completed value type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Trampoline
 * @see BounceStep
 */
public sealed interface Bounce<T> permits Bounce.Done, Bounce.More {

    /**
     * Represents a completed trampoline computation.
     *
     * @param <T> the completed value type
     * @param value the result, including {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     * @see Bounce#done(Object)
     */
    record Done<T>(@Nullable T value) implements Bounce<T> {
    }

    /**
     * Represents one deferred trampoline computation step.
     *
     * @param <T> the completed value type
     * @param next the step that produces the following bounce
     * @author Erik Pförtner
     * @since 0.1.0
     * @see Bounce#more(BounceStep)
     */
    record More<T>(@NotNull BounceStep<T> next) implements Bounce<T> {

        /**
         * Rejects a null deferred step.
         *
         * @throws NullPointerException if {@code next} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public More {
            Objects.requireNonNull(next, "next");
        }
    }

    /**
     * Creates a completed bounce with a nullable value.
     *
     * @param <T> the completed value type
     * @param value the completed value, including {@code null}
     * @return a new completed bounce
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static <T> Bounce<T> done(@Nullable final T value) {
        return new Done<>(value);
    }

    /**
     * Creates a deferred bounce from one non-null step.
     *
     * @param <T> the completed value type
     * @param next the step producing the following bounce
     * @return a new deferred bounce
     * @throws NullPointerException if {@code next} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static <T> Bounce<T> more(@NotNull final BounceStep<T> next) {
        return new More<>(next);
    }
}
