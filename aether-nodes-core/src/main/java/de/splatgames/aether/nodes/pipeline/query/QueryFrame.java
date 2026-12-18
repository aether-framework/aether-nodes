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

package de.splatgames.aether.nodes.pipeline.query;

import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Describes one active query invocation in a cycle, failure or trace.
 *
 * <p>Equality compares the definition by identity, the key structurally and the bounded description textually. The
 * generated hash is consistent with that equality but is not stable across JVM runs because definition identity is
 * process-local. Framework code does not use frames as persistent map keys.
 *
 * <h2>Thread safety</h2>
 * Frames are immutable and thread-safe when their key is immutable.
 *
 * @param query the identity-addressed definition
 * @param key the immutable structural key
 * @param description the bounded human-readable invocation description
 * @author Erik Pförtner
 * @since 0.1.0
 * @see QueryCycle
 */
public record QueryFrame(@NotNull QueryDef<?, ?> query, @NotNull Object key, @NotNull String description) {

    /**
     * Validates that every immutable frame component is present.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public QueryFrame {
        Objects.requireNonNull(query, "query");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(description, "description");
    }

    /**
     * Returns the bounded invocation description used in reports.
     *
     * @return the {@link #description()} component
     */
    @NotNull
    @Override
    public String toString() {
        return this.description;
    }
}
