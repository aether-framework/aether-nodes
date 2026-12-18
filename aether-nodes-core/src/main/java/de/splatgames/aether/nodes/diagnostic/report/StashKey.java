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

package de.splatgames.aether.nodes.diagnostic.report;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Names one independently replaceable kind of deferred diagnostic.
 *
 * <p>The name contains from one through 128 UTF-16 units. A stash slot combines the key with a diagnostic anchor, so
 * equal keys at different source spans remain independent. The record is immutable and thread-safe.
 *
 * @param name the non-empty stable slot name
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Diagnostics#stash(StashKey, de.splatgames.aether.nodes.diagnostic.Diagnostic)
 */
public record StashKey(@NotNull String name) {

    /**
     * Validates the bounded non-empty name.
     *
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is empty or longer than 128 UTF-16 units
     */
    @SuppressWarnings("RequireJavadocComplete")
    public StashKey {
        Objects.requireNonNull(name, "name");
        if (name.isEmpty() || name.length() > 128) {
            throw new IllegalArgumentException("stash key length must be from 1 through 128 UTF-16 units: "
                    + name.length());
        }
    }
}
