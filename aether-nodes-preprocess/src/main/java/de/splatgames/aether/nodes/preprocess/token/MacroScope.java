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

package de.splatgames.aether.nodes.preprocess.token;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Exposes the mutable macro environment during one token-engine callback.
 *
 * <p>{@link #define(MacroDefinition)} validates operator-dependent definition rules before installation. Invalid
 * definitions report their diagnostic and leave the environment unchanged. Replacing a non-equivalent valid definition
 * reports {@code AN0440}; equivalent declarative definitions compare significant token kinds, spellings, and whitespace
 * separation, while procedural definitions are equivalent only by identity.
 *
 * <h2>Lifecycle and thread safety</h2>
 * A view is valid only during the callback that obtains it and is confined to the run's caller thread. Later use throws
 * {@link IllegalStateException}. Once a session stop is recorded, every operation propagates that stop.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TokenDirectiveContext#macros()
 */
@ApiStatus.NonExtendable
public interface MacroScope {

    /**
     * Validates and installs or replaces one definition.
     *
     * @param macro the definition to validate and install
     * @return the replaced definition, or {@code null} when none existed or validation rejected the new definition
     * @throws NullPointerException if {@code macro} or its name is {@code null}
     * @throws IllegalArgumentException if the definition name is empty
     * @throws IllegalStateException if the callback has ended
     */
    @Nullable
    MacroDefinition define(@NotNull final MacroDefinition macro);

    /**
     * Removes one exact name from the current environment.
     *
     * @param name the non-empty exact name
     * @return {@code true} when a definition was removed
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalStateException if the callback has ended
     */
    boolean undefine(@NotNull final String name);

    /**
     * Finds the definition currently visible under an exact name.
     *
     * @param name the exact name to query
     * @return the visible predefined, builtin, or callback-defined macro, or {@code null}
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalStateException if the callback has ended
     */
    @Nullable
    MacroDefinition find(@NotNull final String name);
}
