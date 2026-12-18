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

package de.splatgames.aether.nodes.pipeline;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Names an artifact slot by a unique typed identity.
 *
 * <p>Keys compare by object identity: separate calls to {@link #of(String)} produce distinct keys even for the same
 * name. Applications declare a key once as a {@code static final} constant and share that exact instance. The type
 * parameter is a compile-time contract only; no runtime type token is stored, so an incorrectly associated value is
 * observed as a {@link ClassCastException} at the read call site.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @param <T> value associated with the key
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PhaseContext#require(ArtifactKey)
 */
@SuppressWarnings("UnusedTypeParameter")
public final class ArtifactKey<T> {

    /**
     * Human-readable non-blank artifact name.
     */
    @NotNull
    private final String name;

    /**
     * Stores one validated artifact name.
     *
     * @param name the non-blank name
     */
    private ArtifactKey(@NotNull final String name) {
        this.name = name;
    }

    /**
     * Creates an identity key with the supplied display name.
     *
     * @param <T> value associated with the key
     * @param name the non-blank artifact name, preserved verbatim
     * @return a new identity key
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank according to {@link String#isBlank()}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static <T> ArtifactKey<T> of(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        if (name.isBlank()) {
            throw new IllegalArgumentException("artifact key name must not be blank");
        }
        return new ArtifactKey<>(name);
    }

    /**
     * Returns the display name preserved at construction.
     *
     * @return the non-blank artifact name
     */
    @NotNull
    @Contract(pure = true)
    public String name() {
        return this.name;
    }

    /**
     * Returns a bounded display form without an associated value.
     *
     * @return a string in the form {@code ArtifactKey[name=ast]}
     */
    @NotNull
    @Override
    public String toString() {
        return "ArtifactKey[name=" + this.name + "]";
    }
}
