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

package de.splatgames.aether.nodes.runtime;

import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Describes one guest function frame in an innermost-first stack trace.
 *
 * <p>The location identifies current execution for the innermost frame and the call made into the next inner frame for
 * every outer frame. A location may be unknown. Instances are immutable and thread-safe.
 *
 * @param functionName the guest-visible function name, including an empty name
 * @param location the current or call-site location, or {@code null} when unknown
 * @author Erik Pförtner
 * @since 0.1.0
 * @see GuestStackTrace
 */
public record GuestFrame(@NotNull String functionName, @Nullable Span location) {

    /**
     * Rejects a null function name while permitting an unknown location.
     *
     * @throws NullPointerException if {@code functionName} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public GuestFrame {
        Objects.requireNonNull(functionName, "functionName");
    }
}
