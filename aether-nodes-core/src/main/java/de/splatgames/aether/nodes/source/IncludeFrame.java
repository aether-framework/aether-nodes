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

package de.splatgames.aether.nodes.source;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Describes one included unit and the directive that introduced it.
 *
 * <p>{@link SourceMap#includeStack(SourceId)} returns frames from the innermost included unit outward. A resource may
 * be absent only when a frame was constructed independently of a source map.
 *
 * <h2>Thread safety</h2>
 * The record is immutable and thread-safe.
 *
 * @param unit the included source unit
 * @param directive the include directive span in the parent unit
 * @param resource the included resource identity, when known
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SourceOrigin.Included
 */
public record IncludeFrame(@NotNull SourceId unit, @NotNull Span directive, @Nullable ResourceId resource) {

    /**
     * Validates and creates an include-stack frame.
     *
     * @throws NullPointerException if {@code unit} or {@code directive} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public IncludeFrame {
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(directive, "directive");
    }
}
