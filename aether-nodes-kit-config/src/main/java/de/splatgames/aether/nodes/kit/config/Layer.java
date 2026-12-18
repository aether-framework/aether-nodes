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

package de.splatgames.aether.nodes.kit.config;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Names a source layer and assigns its precedence rank.
 *
 * <p>A greater rank takes precedence when definitions otherwise have the same priority. The name is descriptive and
 * does
 * not participate separately in order comparison. Empty names are permitted. Values are immutable and thread-safe.
 *
 * @param name the descriptive layer name, possibly empty
 * @param rank the signed precedence rank
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Definition#compareOrder(Definition)
 */
public record Layer(@NotNull String name, int rank) {

    /**
     * Schema-provided defaults, ordered below every other possible layer rank.
     */
    @NotNull
    public static final Layer SCHEMA_DEFAULTS = new Layer("schema defaults", Integer.MIN_VALUE);

    /**
     * The ordinary unnamed-source layer at rank zero.
     */
    @NotNull
    public static final Layer DEFAULT = new Layer("default", 0);

    /**
     * Validates and creates a layer.
     *
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Layer {
        Objects.requireNonNull(name, "name");
    }

    /**
     * Creates a layer with a descriptive name and precedence rank.
     *
     * @param name the descriptive name, possibly empty
     * @param rank the signed precedence rank
     * @return a new layer
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Contract(value = "_, _ -> new", pure = true)
    @NotNull
    public static Layer of(@NotNull final String name, final int rank) {
        return new Layer(name, rank);
    }
}
