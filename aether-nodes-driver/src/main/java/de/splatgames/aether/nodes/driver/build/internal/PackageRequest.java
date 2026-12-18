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

package de.splatgames.aether.nodes.driver.build.internal;

import de.splatgames.aether.nodes.driver.build.PackageStep;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Registers one optional package format and its callback for a build.
 *
 * <p>Values are immutable and thread-safe when the supplied callback is thread-safe.
 *
 * @param format non-empty format name used by the package job id
 * @param step packaging callback
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public record PackageRequest(@NotNull String format, @NotNull PackageStep step) {

    /**
     * Validates the format and callback.
     *
     * @throws NullPointerException if a component is {@code null}
     * @throws IllegalArgumentException if {@code format} is empty
     */
    @SuppressWarnings("RequireJavadocComplete")
    public PackageRequest {
        Objects.requireNonNull(format, "format");
        Objects.requireNonNull(step, "step");
        if (format.isEmpty()) {
            throw new IllegalArgumentException("format must not be empty");
        }
    }
}
