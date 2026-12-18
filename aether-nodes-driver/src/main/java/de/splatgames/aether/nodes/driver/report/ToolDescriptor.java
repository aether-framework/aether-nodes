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

package de.splatgames.aether.nodes.driver.report;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.net.URI;
import java.util.Objects;

/**
 * Describes the compiler or language tool that produced a diagnostic report.
 *
 * <p>The name is required and non-empty. A version is optional; callers use {@code null}, rather than an empty string,
 * when no version is available. An information URI is optional and, when present, must be absolute so report consumers
 * can resolve it without a base URI.
 *
 * <h2>Thread safety</h2>
 * Values are immutable and thread-safe.
 *
 * @param name non-empty display name written as the reporting tool name
 * @param version non-empty tool version, or {@code null} when unavailable
 * @param informationUri absolute information URI, or {@code null} when unavailable
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ToolDescriptor(@NotNull String name, @Nullable String version, @Nullable URI informationUri) {

    /**
     * Validates the reporting-tool metadata.
     *
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is empty, {@code version} is empty, or {@code informationUri}
     * is relative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ToolDescriptor {
        Objects.requireNonNull(name, "name");
        if (name.isEmpty()) {
            throw new IllegalArgumentException("tool name must not be empty");
        }
        if (version != null && version.isEmpty()) {
            throw new IllegalArgumentException("tool version must be null or non-empty");
        }
        if (informationUri != null && !informationUri.isAbsolute()) {
            throw new IllegalArgumentException("tool information URI must be absolute: " + informationUri);
        }
    }
}
