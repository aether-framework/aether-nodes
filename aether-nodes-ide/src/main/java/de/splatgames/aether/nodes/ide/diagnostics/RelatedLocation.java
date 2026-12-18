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

package de.splatgames.aether.nodes.ide.diagnostics;

import de.splatgames.aether.nodes.ide.FileRange;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Associates a secondary diagnostic message with a host-local source range.
 *
 * <p>An empty message is valid and represents a secondary label without its own text. Offsets use UTF-16 code units in
 * the file text of the analysis revision that returned the enclosing {@link FileDiagnostic}.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @param location the host-local file and half-open range
 * @param message the rendered secondary-label message, possibly empty
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FileDiagnostic#related()
 */
public record RelatedLocation(@NotNull FileRange location, @NotNull String message) {

    /**
     * Validates that both components are present.
     *
     * @throws NullPointerException if {@code location} or {@code message} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public RelatedLocation {
        Objects.requireNonNull(location, "location");
        Objects.requireNonNull(message, "message");
    }

    /**
     * Returns a bounded location and message-size summary.
     *
     * @return the host-local location and message length
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "RelatedLocation[location=" + this.location + ", messageLength=" + this.message.length() + "]";
    }
}
