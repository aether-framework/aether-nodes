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

package de.splatgames.aether.nodes.source.hygiene;

import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Implements the identity-stable no-hygiene strategy with deterministic text.
 *
 * <p>An enum supplies a single identity and a stable {@link #toString()} representation without the run-dependent class
 * and identity suffix of a lambda. It is package-private because only {@link Hygiene#NONE} is public.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Hygiene#NONE
 */
enum NoHygiene implements Hygiene {

    /**
     * The sole strategy instance exposed as {@link Hygiene#NONE}.
     */
    INSTANCE;

    /**
     * Ignores the input context after enforcing the namespace contract.
     *
     * @param context the context to ignore
     * @param namespace the required namespace token
     * @return {@link SyntaxContext#ROOT}
     * @throws NullPointerException if {@code namespace} is {@code null}
     */
    @Override
    public int normalize(final int context, @NotNull final Object namespace) {
        Objects.requireNonNull(namespace, "namespace");
        return SyntaxContext.ROOT;
    }

    /**
     * Returns the public constant's stable name.
     *
     * @return {@code Hygiene.NONE}
     */
    @NotNull
    @Override
    public String toString() {
        return "Hygiene.NONE";
    }
}
