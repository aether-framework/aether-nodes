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

package de.splatgames.aether.nodes.analysis.graph;

import de.splatgames.aether.nodes.analysis.Symbol;
import de.splatgames.aether.nodes.analysis.Visibility;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Decides accessibility using both a declaration and the path used to reach it.
 *
 * <h2>Contract</h2>
 * Implementations are pure and deterministic. A denial is a non-empty English phrase with a lower-case start and no
 * trailing period. A {@code null} result allows the candidate. Inaccessible candidates neither win nor shadow an
 * accessible declaration; when all candidates are denied, resolution reports the first denial in traversal order.
 *
 * <p>The path is an unmodifiable snapshot from the lookup's start scope to the declaring scope. It is empty for a
 * declaration in the start scope and may be retained by the implementation. Returning an empty denial makes the
 * resolving call fail with {@link IllegalStateException}. Supplying a path policy disables result sharing inside that
 * call because the same scope can be reached through observably different paths.
 *
 * <h2>Thread safety</h2>
 * An implementation must be thread-safe when the graph is resolved concurrently with it.
 *
 * @param <S> the symbol type inspected by the policy
 * @param <L> the edge-label enum
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Visibility
 */
@FunctionalInterface
public interface PathVisibility<S extends Symbol, L extends Enum<L>> {

    /**
     * Returns why the declaration is inaccessible along the path, or {@code null} when it is accessible.
     *
     * @param symbol the declaration to inspect
     * @param path the complete start-to-declaration path
     * @return {@code null} for access; otherwise a stable non-empty denial phrase
     */
    @Nullable
    @ApiStatus.OverrideOnly
    @Contract(pure = true)
    String denial(@NotNull final S symbol, @NotNull @Unmodifiable final List<ResolutionStep<L>> path);
}
