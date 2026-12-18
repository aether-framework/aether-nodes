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

package de.splatgames.aether.nodes.driver.output;

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.driver.cache.Digest;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Describes outputs written, retained unchanged, hashed, or rejected by one transaction commit.
 *
 * <p>Written and unchanged paths are sorted in {@link OutputPath} order. Digests contain exactly their union. A
 * validation failure writes nothing and returns empty path and digest collections. Values are immutable and
 * thread-safe.
 *
 * @param written paths whose target bytes changed
 * @param unchanged paths whose existing target bytes already matched
 * @param digests SHA-256 digest for every written and unchanged path
 * @param problems collision or I/O diagnostics
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record CommitReport(@NotNull @Unmodifiable List<OutputPath> written,
        @NotNull @Unmodifiable List<OutputPath> unchanged,
        @NotNull @Unmodifiable SortedMap<OutputPath, Digest> digests,
        @NotNull DiagnosticList problems) {

    /**
     * Defensively copies all collections into immutable natural ordering.
     *
     * @throws NullPointerException if a component, key, value, or list element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public CommitReport {
        written = List.copyOf(Objects.requireNonNull(written, "written"));
        unchanged = List.copyOf(Objects.requireNonNull(unchanged, "unchanged"));
        digests = Collections.unmodifiableSortedMap(new TreeMap<>(Objects.requireNonNull(digests, "digests")));
        Objects.requireNonNull(problems, "problems");
    }

    /**
     * Reports whether the commit has no collision or I/O problem.
     *
     * @return {@code true} exactly when {@link #problems()} is empty
     */
    public boolean isSuccess() {
        return this.problems.isEmpty();
    }
}
