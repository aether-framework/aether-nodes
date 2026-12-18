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

package de.splatgames.aether.nodes.preprocess.directive.internal;

import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;

/**
 * Captures externally comparable activity, inactive ranges, diagnostics, and host calls for one conditional script.
 *
 * <p>All lists are defensively copied, immutable, and retain encounter order. Instances are immutable and thread-safe.
 *
 * @param activity activity of each processed directive's following body line
 * @param ranges non-empty inactive ranges in closing order
 * @param diagnostics compact structural and evaluation diagnostics in emission order
 * @param hostLog condition-evaluation and extra-argument calls in encounter order
 * @param hostState callback-visible conditional state in encounter order
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Observation(@NotNull List<Boolean> activity,
        @NotNull List<Span> ranges,
        @NotNull List<String> diagnostics,
        @NotNull List<String> hostLog,
        @NotNull List<String> hostState) {

    /**
     * Defensively copies every observation list.
     *
     * @throws NullPointerException if a list or element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Observation {
        activity = List.copyOf(Objects.requireNonNull(activity, "activity"));
        ranges = List.copyOf(Objects.requireNonNull(ranges, "ranges"));
        diagnostics = List.copyOf(Objects.requireNonNull(diagnostics, "diagnostics"));
        hostLog = List.copyOf(Objects.requireNonNull(hostLog, "hostLog"));
        hostState = List.copyOf(Objects.requireNonNull(hostState, "hostState"));
    }
}
