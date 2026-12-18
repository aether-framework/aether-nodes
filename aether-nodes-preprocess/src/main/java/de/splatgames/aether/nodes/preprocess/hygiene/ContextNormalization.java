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

package de.splatgames.aether.nodes.preprocess.hygiene;

import org.jetbrains.annotations.ApiStatus;

/**
 * Selects which expansion marks affect a language-defined namespace.
 *
 * <p>The declaration order is closed forever. A policy chooses one constant per namespace and applies it to each
 * syntax context.
 *
 * <h2>Thread safety</h2>
 * Enum constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HygienePolicy
 */
@ApiStatus.Experimental
public enum ContextNormalization {

    /**
     * Disables hygiene for the namespace and maps every context to
     * {@link de.splatgames.aether.nodes.source.hygiene.SyntaxContext#ROOT}.
     */
    IGNORE,

    /**
     * Keeps only opaque marks, which is appropriate for item-like namespaces.
     *
     * @see HygieneTable#normalizeToOpaque(int)
     */
    OPAQUE,

    /**
     * Keeps opaque and semi-opaque marks, which is appropriate for local and label namespaces.
     *
     * @see HygieneTable#normalizeToSemiOpaque(int)
     */
    SEMI_OPAQUE,

    /**
     * Keeps every mark exactly as derived.
     */
    EXACT
}
