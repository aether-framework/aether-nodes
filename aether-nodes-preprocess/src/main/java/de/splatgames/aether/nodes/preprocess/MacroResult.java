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

package de.splatgames.aether.nodes.preprocess;

import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Describes whether a procedural macro emitted an expansion or reported an error.
 *
 * <p>The permitted set is closed forever, so exhaustive switches are safe. Both variants are immutable and thread-safe.
 * Two {@link Failed} values compare equal whenever both hold valid proofs because {@link ErrorReported} equality is
 * type-based.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see #expanded()
 */
public sealed interface MacroResult permits MacroResult.Expanded, MacroResult.Failed {

    /**
     * Indicates that a procedural macro emitted its expansion through the session emitter.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Expanded() implements MacroResult {

        /**
         * Stores the shared success value.
         */
        private static final Expanded INSTANCE = new Expanded();
    }

    /**
     * Indicates that a procedural macro reported an error and its invocation remains verbatim as error output.
     *
     * <p>A token preprocessor retains an error token, while a text preprocessor retains the invocation text.
     *
     * @param proof proof minted by the reported error
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Failed(@NotNull ErrorReported proof) implements MacroResult {

        /**
         * Rejects a missing diagnostic proof.
         *
         * @throws NullPointerException if {@code proof} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Failed {
            Objects.requireNonNull(proof, "proof");
        }
    }

    /**
     * Returns the shared successful result.
     *
     * @return one shared {@link Expanded} instance
     */
    @NotNull
    @Contract(pure = true)
    static MacroResult expanded() {
        return Expanded.INSTANCE;
    }
}
