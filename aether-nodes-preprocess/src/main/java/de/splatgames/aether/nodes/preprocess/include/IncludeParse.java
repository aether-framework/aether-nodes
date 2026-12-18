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

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Holds a loader-defined resource value and the include requests discovered while parsing it.
 *
 * <p>Requests are defensively copied, retained in loader order, and processed in that order. The contained value
 * follows the caller-defined type's immutability and thread-safety contract.
 *
 * @param <U> the loader-defined parsed value type
 * @param value the non-null parsed resource value
 * @param requests the non-null include requests in processing order
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record IncludeParse<U>(@NotNull U value, @NotNull @Unmodifiable List<IncludeRequest> requests) {

    /**
     * Validates the value and snapshots the request list including its elements.
     *
     * @throws NullPointerException if {@code value}, {@code requests}, or a request element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public IncludeParse {
        Objects.requireNonNull(value, "value");
        requests = List.copyOf(Objects.requireNonNull(requests, "requests"));
    }
}
