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

/**
 * Normalizes syntax contexts for name declaration and lookup.
 *
 * <p>{@link #normalize(int, Object)} returns the binding context under which a name carrying the supplied syntax
 * context participates in a language-defined namespace. A namespace is normally an enum constant compared by identity,
 * but its
 * representation is controlled by the language. Implementations are pure, deterministic and thread-safe, never throw
 * for a non-null namespace and map {@link SyntaxContext#ROOT} to itself for every namespace.
 *
 * <h2>No-hygiene fast path</h2>
 * {@link #NONE} means that every context normalizes to {@link SyntaxContext#ROOT}. Consumers compare the implementation
 * by identity with {@code hygiene == Hygiene.NONE} and can skip normalization entirely.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=hygiene :
 * return hygiene == Hygiene.NONE ? SyntaxContext.ROOT : hygiene.normalize(context, namespace);
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SyntaxContext
 * @see HygieneMode
 */
@FunctionalInterface
public interface Hygiene {

    /**
     * Disables hygiene and normalizes every context to {@link SyntaxContext#ROOT}.
     *
     * <p>The singleton is compared by identity. Calling it directly still rejects a null namespace.
     */
    @NotNull
    Hygiene NONE = NoHygiene.INSTANCE;

    /**
     * Returns the binding context for a syntax context in a namespace.
     *
     * @param context the syntax context to normalize; implementations accept every {@code int}
     * @param namespace the language-defined namespace
     * @return the normalized binding context
     * @throws NullPointerException if {@code namespace} is {@code null}
     */
    int normalize(final int context, @NotNull final Object namespace);
}
