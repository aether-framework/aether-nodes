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

package de.splatgames.aether.nodes.preprocess.include;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceUnit;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Represents one canonical resource resolved into a source unit and a loader-defined parsed value.
 *
 * <p>Equality includes the source-unit instance, matching the source model's identity equality. Hashing uses the unit's
 * stable lineage-local index rather than its identity hash. The record is immutable and thread-safe when {@code U} is
 * immutable and thread-safe.
 *
 * @param <U> the loader-defined parsed value type
 * @param resource the canonical resource identity used by the graph cache
 * @param unit the live source unit holding the resource content
 * @param value the non-null loader-defined parsed value
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record IncludeNode<U>(@NotNull ResourceId resource, @NotNull SourceUnit unit, @NotNull U value) {

    /**
     * Validates the required components.
     *
     * @throws NullPointerException if any component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public IncludeNode {
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(value, "value");
    }

    /**
     * Compares the canonical resource, source-unit identity, and parsed value.
     *
     * @param other the candidate value
     * @return {@code true} when all record components are equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        if (!(other instanceof IncludeNode<?> node)) {
            return false;
        }
        return this.resource.equals(node.resource)
                && Objects.equals(this.unit, node.unit)
                && this.value.equals(node.value);
    }

    /**
     * Hashes the canonical resource, stable source-unit index, and parsed value.
     *
     * @return a deterministic hash consistent with {@link #equals(Object)}
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.resource, this.unit.index(), this.value);
    }

    /**
     * Returns a bounded summary without printing caller-defined parsed data.
     *
     * @return the canonical resource and source-unit id
     */
    @NotNull
    @Override
    public String toString() {
        return "IncludeNode[" + this.resource.canonical() + ", " + this.unit.id() + ']';
    }
}
