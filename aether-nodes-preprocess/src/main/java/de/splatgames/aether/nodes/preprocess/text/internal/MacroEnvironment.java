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

package de.splatgames.aether.nodes.preprocess.text.internal;

import de.splatgames.aether.nodes.preprocess.text.TextMacro;
import de.splatgames.aether.nodes.preprocess.text.TextMacroScope;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * Implements one callback-scoped macro environment over a session-owned mutable map.
 *
 * <p>Every operation validates lifecycle before touching the map and validates reported macro names even for custom
 * procedural implementations. The mutation callback lets the session distinguish an unchanged predefined root table.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class MacroEnvironment implements TextMacroScope {

    /**
     * Stores the session-owned current environment.
     */
    @NotNull
    private final Map<String, TextMacro> macros;

    /**
     * Reports whether the owning callback remains active.
     */
    @NotNull
    private final BooleanSupplier valid;

    /**
     * Records a successful definition-map mutation in the owning session.
     */
    @NotNull
    private final Runnable onMutation;

    /**
     * Creates a scoped view over one mutable environment.
     *
     * @param macros the session-owned environment map
     * @param valid the callback lifecycle predicate
     * @param onMutation the hook invoked after a successful map change
     * @throws NullPointerException if an argument is {@code null}
     */
    public MacroEnvironment(@NotNull final Map<String, TextMacro> macros,
            @NotNull final BooleanSupplier valid,
            @NotNull final Runnable onMutation) {
        this.macros = Objects.requireNonNull(macros, "macros");
        this.valid = Objects.requireNonNull(valid, "valid");
        this.onMutation = Objects.requireNonNull(onMutation, "onMutation");
    }

    /**
     * Defines or replaces a validated macro.
     *
     * @param macro the macro to install
     * @return the replaced definition, or {@code null}
     * @throws NullPointerException if {@code macro} or its name is {@code null}
     * @throws IllegalArgumentException if its reported name is invalid
     * @throws IllegalStateException if the callback has ended
     */
    @Nullable
    @Override
    public TextMacro define(@NotNull final TextMacro macro) {
        this.requireValid();
        final TextMacro checked = Objects.requireNonNull(macro, "macro");
        final String name = TextNames.requireMacroName("macro.name", checked.name());
        final TextMacro previous = this.macros.put(name, checked);
        this.onMutation.run();
        return previous;
    }

    /**
     * Removes one validated name.
     *
     * @param name the macro name to remove
     * @return {@code true} when a definition existed
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is invalid
     * @throws IllegalStateException if the callback has ended
     */
    @Override
    public boolean undefine(@NotNull final String name) {
        this.requireValid();
        final String checked = TextNames.requireMacroName("name", name);
        if (this.macros.remove(checked) != null) {
            this.onMutation.run();
            return true;
        }
        return false;
    }

    /**
     * Finds one validated exact name.
     *
     * @param name the macro name to find
     * @return the definition, or {@code null}
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is invalid
     * @throws IllegalStateException if the callback has ended
     */
    @Nullable
    @Override
    public TextMacro find(@NotNull final String name) {
        this.requireValid();
        return this.macros.get(TextNames.requireMacroName("name", name));
    }

    /**
     * Rejects access after callback invalidation.
     *
     * @throws IllegalStateException if the lifecycle predicate is false
     */
    private void requireValid() {
        if (!this.valid.getAsBoolean()) {
            throw new IllegalStateException("text macro scope is no longer valid");
        }
    }
}
