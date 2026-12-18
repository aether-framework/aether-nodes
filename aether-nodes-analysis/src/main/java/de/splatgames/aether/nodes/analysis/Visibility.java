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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Decides whether a symbol is accessible at a captured reference site.
 *
 * <h2>Contract</h2>
 * Implementations are pure and deterministic. A denial is a non-empty English phrase with a lower-case start and no
 * trailing period, such as {@code it is private to module core}. Inaccessible candidates neither win nor shadow an
 * accessible declaration. When no accessible declaration remains, resolution reports the first denied candidate and
 * its reason through {@link Resolution.Inaccessible}.
 *
 * <h2>Thread safety</h2>
 * An implementation is thread-safe once the declaration environment it captures is frozen.
 *
 * @param <S> the symbol type inspected by the policy
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Resolution.Inaccessible
 */
@FunctionalInterface
public interface Visibility<S extends Symbol> {

    /**
     * Returns why the symbol is inaccessible, or {@code null} when it is accessible.
     *
     * @param symbol the symbol to inspect
     * @return {@code null} for an accessible symbol; otherwise a stable non-empty denial phrase
     */
    @Nullable
    @ApiStatus.OverrideOnly
    @Contract(pure = true)
    String denial(@NotNull final S symbol);
}
