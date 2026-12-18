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

import de.splatgames.aether.nodes.json.JsonValue;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Registers one external job request in build configuration order.
 *
 * <p>Values are immutable and thread-safe because JSON values are immutable.
 *
 * @param executor non-empty configured executor name
 * @param payload immutable executor-specific payload
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public record ExternalJobRequest(@NotNull String executor, @NotNull JsonValue payload) {

    /**
     * Validates the executor and payload.
     *
     * @throws NullPointerException if a component is {@code null}
     * @throws IllegalArgumentException if {@code executor} is empty
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ExternalJobRequest {
        Objects.requireNonNull(executor, "executor");
        Objects.requireNonNull(payload, "payload");
        if (executor.isEmpty()) {
            throw new IllegalArgumentException("executor must not be empty");
        }
    }
}
