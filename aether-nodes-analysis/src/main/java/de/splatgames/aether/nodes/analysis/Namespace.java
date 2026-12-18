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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Locale;

/**
 * Identifies a category in which symbols are declared and looked up.
 *
 * <h2>Usage</h2>
 * A language normally uses an enum so each namespace has stable identity and a stable name.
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
 * {@link #name()} returns the same non-empty value on every call. {@link #allowsOverloads()} is constant for the life
 * of a namespace. A namespace that permits overloads allows several declarations of the same name to coexist; lookup
 * can then produce {@link Resolution.Overloaded}. A namespace that does not permit them rejects a second declaration
 * and equal-precedence matches can produce {@link Resolution.Ambiguous}.
 *
 * <p>Consumers compare namespaces with {@link Object#equals(Object)}. Enum constants therefore use identity. A custom
 * implementation supplies stable, consistent {@link Object#equals(Object)} and {@link Object#hashCode()} methods.
 *
 * <h2>Thread safety</h2>
 * Implementations are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Symbol#namespace()
 */
public interface Namespace {

    /**
     * Returns the stable programmatic namespace name.
     *
     * <p>An enum implementation inherits the required result from {@link Enum#name()}.
     *
     * @return a stable, non-empty name
     */
    @NotNull
    @Contract(pure = true)
    String name();

    /**
     * Reports whether declarations with the same name may coexist in the namespace.
     *
     * @return {@code true} when lookup may yield an overload set; {@code false} by default
     */
    @Contract(pure = true)
    default boolean allowsOverloads() {
        return false;
    }

    /**
     * Returns the namespace phrase used in human-readable messages.
     *
     * <p>The default lower-cases {@link #name()} with {@link Locale#ROOT} and replaces underscores with spaces, so
     * {@code TYPE_ALIAS} becomes {@code type alias}. Implementations may return another stable non-empty phrase.
     *
     * @return the stable human-readable namespace phrase
     */
    @NotNull
    @Contract(pure = true)
    default String displayName() {
        return name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }
}
