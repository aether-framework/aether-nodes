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

package de.splatgames.aether.nodes.preprocess.text;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Gives a text callback controlled access to the current macro environment.
 *
 * <p>Textual includes use their includer's environment. Structural includes expose a fresh environment seeded from the
 * run's predefined table and discard its mutations on exit. Names are case-sensitive.
 *
 * <h2>Lifecycle and thread safety</h2>
 * A scope is valid only during the callback that receives its owning context. Later use throws
 * {@link IllegalStateException}. Scopes are mutable and confined to one run thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TextDirectiveContext#macros()
 */
@ApiStatus.NonExtendable
public interface TextMacroScope {

    /**
     * Defines or replaces a macro.
     *
     * @param macro the macro to install under its validated name
     * @return the replaced definition, or {@code null} when the name was absent
     * @throws NullPointerException if {@code macro} or its name is {@code null}
     * @throws IllegalArgumentException if the macro's reported name is invalid
     * @throws IllegalStateException if the callback has ended
     */
    @Nullable
    TextMacro define(@NotNull final TextMacro macro);

    /**
     * Removes one macro name.
     *
     * @param name the valid case-sensitive macro name
     * @return {@code true} when a definition was removed
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is invalid
     * @throws IllegalStateException if the callback has ended
     */
    boolean undefine(@NotNull final String name);

    /**
     * Finds one visible macro definition.
     *
     * @param name the valid case-sensitive macro name
     * @return the current definition, or {@code null} when absent
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is invalid
     * @throws IllegalStateException if the callback has ended
     */
    @Nullable
    TextMacro find(@NotNull final String name);
}
