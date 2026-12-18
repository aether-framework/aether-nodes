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

package de.splatgames.aether.nodes.ide.internal;

import de.splatgames.aether.nodes.ide.FileId;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Names one lazily loaded disk input in one analysis-host engine generation.
 *
 * <p>The environment is compared by identity because each generation owns exactly one environment. Hashing uses only
 * the file: within one engine it is the field that distinguishes keys, and no runtime identity enters the hash.
 *
 * @param environment the owning engine-generation environment
 * @param file the host-lifetime file identity
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public record DiskKey(@NotNull HostEnvironment environment, @NotNull FileId file) {

    /**
     * Validates that both key components are present.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public DiskKey {
        Objects.requireNonNull(environment, "environment");
        Objects.requireNonNull(file, "file");
    }

    /**
     * Compares the generation environment by identity and the file by value.
     *
     * @param object the value to compare
     * @return {@code true} when both keys name the same generation and file
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    @SuppressWarnings("ReferenceEquality")
    public boolean equals(@Nullable final Object object) {
        return this == object || (object instanceof DiskKey other
                && this.environment == other.environment
                && this.file.equals(other.file));
    }

    /**
     * Hashes the only key field that differs within an engine.
     *
     * @return the deterministic file hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return this.file.hashCode();
    }

    /**
     * Returns a bounded description without environment identity.
     *
     * @return the generation number and file index
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "DiskKey[generation=" + this.environment.generation() + ", file=" + this.file.index() + "]";
    }
}
