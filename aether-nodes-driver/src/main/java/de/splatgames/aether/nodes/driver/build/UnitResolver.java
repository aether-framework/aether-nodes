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

package de.splatgames.aether.nodes.driver.build;

import de.splatgames.aether.nodes.driver.input.UnitId;
import de.splatgames.aether.nodes.source.SourceUnit;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Resolves a scanner's source-language reference to one planned unit.
 *
 * <p>The resolver supplied by the driver rejects empty, absolute, backslash-containing, NUL-containing, and malformed
 * references. It normalizes relative path segments and searches the source unit's directory, source root, then other
 * roots in declaration order. It returns {@code null} when a reference is rejected or no planned unit matches.
 * Implementations are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see UnitScanner
 */
@FunctionalInterface
public interface UnitResolver {

    /**
     * Resolves a reference from one planned unit.
     *
     * @param from planned source unit containing the reference
     * @param reference source-language reference text
     * @return resolved planned unit, or {@code null}
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code from} is not known to the resolver
     */
    @Nullable
    UnitId resolve(@NotNull final UnitId from, @NotNull final String reference);

    /**
     * Resolves a reference from a source unit supplied to a scanner.
     *
     * <p>The driver associates each scanner source with its planned unit identity and overrides this overload.
     * The default implementation has no such association and returns {@code null}; custom resolvers that accept
     * source units override that overload.
     *
     * @param from loaded source containing the reference
     * @param reference source-language reference text
     * @return resolved planned unit, or {@code null} when no association or planned unit exists
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    default UnitId resolve(@NotNull final SourceUnit from, @NotNull final String reference) {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(reference, "reference");
        return null;
    }
}
