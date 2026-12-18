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
 * Identifies a compiled guest call expression and its optional source location.
 *
 * <p>A language creates one value per call expression and reuses it for every execution. The execution context retains
 * the reference directly in its shadow stack. Empty callee names and unknown locations are permitted. Instances are
 * immutable and thread-safe.
 *
 * @param calleeName the guest-visible name of the called function, including an empty name
 * @param span the call-expression location, or {@code null} when unknown
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExecutionContext#enterCall(GuestCallSite)
 */
public record GuestCallSite(@NotNull String calleeName, @Nullable Span span) {

    /**
     * Rejects a null callee name while permitting an unknown location.
     *
     * @throws NullPointerException if {@code calleeName} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public GuestCallSite {
        Objects.requireNonNull(calleeName, "calleeName");
    }
}
