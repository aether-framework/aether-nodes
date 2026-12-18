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

package de.splatgames.aether.nodes.analysis;

import de.splatgames.aether.nodes.source.hygiene.SyntaxContext;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Describes a language declaration that participates in name resolution.
 *
 * <h2>Usage</h2>
 * A language normally represents symbols as immutable records carrying its own source and type information.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=analysisSymbols :
 * enum Ns implements Namespace {
 *     VALUE,
 *     FUNCTION {
 *         @Override
 *         public boolean allowsOverloads() {
 *             return true;
 *         }
 *     }
 * }
 * record Var(@NotNull Name name, @NotNull Namespace namespace) implements Symbol {
 * }
 * final Symbol value = new Var(Name.of("count"), Ns.VALUE);
 * final Symbol function = new Var(Name.of("count"), Ns.FUNCTION);
 * return function.namespace().displayName() + " " + value.name();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * Accessors return the same values on every call. A {@code null} name or namespace breaks the SPI contract and is
 * rejected by framework consumers with an {@link IllegalStateException} that names the implementation type. Symbols
 * provide structural, inexpensive {@link Object#equals(Object)} and {@link Object#hashCode()} implementations because
 * resolution outcomes compare their symbols; records satisfy that requirement for immutable components.
 *
 * <h2>Thread safety</h2>
 * Implementations are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Resolution
 */
public interface Symbol {

    /**
     * Returns the declaration's exact name.
     *
     * @return the stable non-null declaration name
     */
    @NotNull
    @Contract(pure = true)
    Name name();

    /**
     * Returns the namespace in which the declaration participates.
     *
     * @return the stable non-null namespace
     */
    @NotNull
    @Contract(pure = true)
    Namespace namespace();

    /**
     * Returns the hygiene context of the declaring identifier.
     *
     * <p>Languages without hygiene retain the default {@link SyntaxContext#ROOT}. A language with hygiene derives the
     * context from the declaration's source location. Lookups normalise it through
     * {@link de.splatgames.aether.nodes.source.hygiene.Hygiene} before comparing declarations.
     *
     * @return the stable syntax-context identifier; {@link SyntaxContext#ROOT} by default
     */
    @Contract(pure = true)
    default int syntaxContext() {
        return SyntaxContext.ROOT;
    }
}
