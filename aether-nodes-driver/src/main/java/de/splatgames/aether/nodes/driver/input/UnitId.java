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

package de.splatgames.aether.nodes.driver.input;

import de.splatgames.aether.nodes.driver.internal.RelativePathRule;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Identifies one compiler input by a logical root and a portable path below it.
 *
 * <p>A root contains from 1 through 128 ASCII letters, digits, dots, underscores, or hyphens. A path contains at most
 * 4,096 UTF-16 units, uses forward slashes, is relative, and has no empty, {@code .}, or {@code ..} segment, backslash,
 * NUL, or unpaired surrogate. Colons are allowed in a path. The wire form is {@code root:path} and splits at its first
 * colon.
 *
 * <p>Values are immutable, thread-safe, and ordered first by root and then by path using
 * {@link String#compareTo(String)}.
 *
 * @param root logical source-root name
 * @param path canonical path relative to the root
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record UnitId(@NotNull String root, @NotNull String path) implements Comparable<UnitId> {

    /**
     * Validates the logical root and portable path.
     *
     * @throws NullPointerException if {@code root} or {@code path} is {@code null}
     * @throws IllegalArgumentException if either component violates its documented grammar
     */
    @SuppressWarnings("RequireJavadocComplete")
    public UnitId {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(path, "path");
        RelativePathRule.requireValidRoot(root, "unit root");
        RelativePathRule.requireValid(path, "unit path");
    }

    /**
     * Parses a canonical {@code root:path} wire representation.
     *
     * <p>The first colon separates the components; later colons remain part of the path.
     *
     * @param wire wire representation to parse
     * @return the validated unit identity
     * @throws NullPointerException if {@code wire} is {@code null}
     * @throws IllegalArgumentException if no colon is present or either component is invalid
     */
    @NotNull
    public static UnitId parse(@NotNull final String wire) {
        Objects.requireNonNull(wire, "wire");
        final int separator = wire.indexOf(':');
        if (separator < 0) {
            throw new IllegalArgumentException("unit id \"" + wire + "\" is invalid: missing ':' separator");
        }
        return new UnitId(wire.substring(0, separator), wire.substring(separator + 1));
    }

    /**
     * Returns the canonical wire representation.
     *
     * @return {@code root:path}
     */
    @NotNull
    public String toWire() {
        return this.root + ':' + this.path;
    }

    /**
     * Compares unit identities in deterministic wire-component order.
     *
     * @param other identity to compare with
     * @return a negative integer, zero, or a positive integer as this identity sorts before, with, or after the other
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Override
    public int compareTo(@NotNull final UnitId other) {
        Objects.requireNonNull(other, "other");
        final int roots = this.root.compareTo(other.root);
        return roots != 0 ? roots : this.path.compareTo(other.path);
    }

    /**
     * Returns the canonical wire representation.
     *
     * @return the same value as {@link #toWire()}
     */
    @NotNull
    @Override
    public String toString() {
        return this.toWire();
    }
}
