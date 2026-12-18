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

package de.splatgames.aether.nodes.preprocess;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Records one include request and the source or failure state that resulted from it.
 *
 * <p>Entered and cached edges name both the canonical target and its source unit. Guarded and once-skipped edges name a
 * target but no unit. Failed edges never name a unit; they name a target only when resource lookup succeeded before a
 * later cycle, depth, load, or source-limit failure. Instances are immutable and thread-safe.
 *
 * @param directive the caller-supplied include diagnostic anchor
 * @param request the request text passed to the resolver
 * @param target the canonical target after successful lookup, or {@code null} when lookup failed
 * @param unit the entered or cached source unit, otherwise {@code null}
 * @param kind the observed include outcome
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record IncludeEdge(@NotNull Span directive,
        @NotNull String request,
        @Nullable ResourceId target,
        @Nullable SourceId unit,
        @NotNull IncludeEdgeKind kind) {

    /**
     * Validates component nullness and the target/unit shape required by the edge kind.
     *
     * @throws NullPointerException if {@code directive}, {@code request}, or {@code kind} is {@code null}
     * @throws IllegalArgumentException if {@code target} or {@code unit} contradicts {@code kind}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public IncludeEdge {
        Objects.requireNonNull(directive, "directive");
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(kind, "kind");
        switch (kind) {
            case ENTERED, CACHED -> {
                requirePresent(kind, "target", target);
                requirePresent(kind, "unit", unit);
            }
            case SKIPPED_GUARDED, SKIPPED_ONCE -> {
                requirePresent(kind, "target", target);
                requireAbsent(kind, "unit", unit);
            }
            case FAILED -> requireAbsent(kind, "unit", unit);
        }
    }

    /**
     * Compares all record components structurally.
     *
     * @param other the candidate value
     * @return {@code true} when all components are equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        if (!(other instanceof IncludeEdge edge)) {
            return false;
        }
        return this.directive.equals(edge.directive)
                && this.request.equals(edge.request)
                && Objects.equals(this.target, edge.target)
                && Objects.equals(this.unit, edge.unit)
                && this.kind == edge.kind;
    }

    /**
     * Computes a deterministic hash from structural components and the frozen kind ordinal.
     *
     * <p>The kind's ordinal rather than its identity hash keeps the result stable across JVM runs.
     *
     * @return a deterministic hash consistent with record equality
     */
    @Override
    public int hashCode() {
        return 31 * Objects.hash(this.directive, this.request, this.target, this.unit) + this.kind.ordinal();
    }

    /**
     * Requires one kind-specific component to be present.
     *
     * @param kind the edge kind being validated
     * @param component the component name
     * @param value the nullable component value
     * @throws IllegalArgumentException if {@code value} is {@code null}
     */
    private static void requirePresent(@NotNull final IncludeEdgeKind kind,
            @NotNull final String component,
            @Nullable final Object value) {
        if (value == null) {
            throw new IllegalArgumentException(kind + " requires non-null " + component + ", got null");
        }
    }

    /**
     * Requires one kind-specific component to be absent.
     *
     * @param kind the edge kind being validated
     * @param component the component name
     * @param value the nullable component value
     * @throws IllegalArgumentException if {@code value} is non-null
     */
    private static void requireAbsent(@NotNull final IncludeEdgeKind kind,
            @NotNull final String component,
            @Nullable final Object value) {
        if (value != null) {
            throw new IllegalArgumentException(kind + " requires null " + component + ", got " + value);
        }
    }
}
