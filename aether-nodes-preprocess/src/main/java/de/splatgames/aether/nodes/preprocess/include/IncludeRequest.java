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

import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Couples one include's diagnostic anchor with the request text passed to resource resolution.
 *
 * <p>The request text is passed to a resource resolver verbatim. Empty text is valid input and lets the resolver report
 * an invalid request. The directive is used for every diagnostic and as the origin site of an entered source unit; a
 * loader chooses whether it spans the full directive or only its argument. Instances are immutable and thread-safe.
 *
 * @param directive the diagnostic and source-origin anchor
 * @param request the resource request passed to the resolver verbatim
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record IncludeRequest(@NotNull Span directive, @NotNull String request) {

    /**
     * Validates the required components.
     *
     * @throws NullPointerException if {@code directive} or {@code request} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public IncludeRequest {
        Objects.requireNonNull(directive, "directive");
        Objects.requireNonNull(request, "request");
    }
}
