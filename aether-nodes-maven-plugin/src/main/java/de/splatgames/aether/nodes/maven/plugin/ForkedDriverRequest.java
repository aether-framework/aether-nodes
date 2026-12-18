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

package de.splatgames.aether.nodes.maven.plugin;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Carries one compiler-driver invocation from the Maven JVM to its worker JVM.
 *
 * <p>Paths are represented as strings because the host and worker run on the same machine and the value crosses a JSON
 * boundary. Arguments preserve their caller order. Environment entries are copied and exposed in natural name order so
 * the wire representation is deterministic.
 *
 * <p>Instances are immutable and thread-safe. The public type is internal Maven wiring and is not an extension point.
 *
 * @param language selected compiler language, never empty
 * @param provider binary name of the provider selected in the Maven JVM, never empty
 * @param arguments complete driver argument list in invocation order
 * @param workingDirectory project working-directory path, never empty
 * @param iceReportDirectory project-local internal-error report directory, never empty
 * @param environment invocation environment in natural name order
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ForkedDriverTask
 */
@ApiStatus.Internal
public record ForkedDriverRequest(@NotNull String language,
        @NotNull String provider,
        @NotNull @Unmodifiable List<String> arguments,
        @NotNull String workingDirectory,
        @NotNull String iceReportDirectory,
        @NotNull @Unmodifiable Map<String, String> environment) {

    /**
     * Validates scalar components and copies collection components.
     *
     * @throws NullPointerException if a component, argument, environment name, or environment value is {@code null}
     * @throws IllegalArgumentException if a required text component or environment name is empty
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ForkedDriverRequest {
        Objects.requireNonNull(language, "language");
        Objects.requireNonNull(provider, "provider");
        arguments = List.copyOf(Objects.requireNonNull(arguments, "arguments"));
        Objects.requireNonNull(workingDirectory, "workingDirectory");
        Objects.requireNonNull(iceReportDirectory, "iceReportDirectory");
        Objects.requireNonNull(environment, "environment");
        if (language.isEmpty()) {
            throw new IllegalArgumentException("language must not be empty");
        }
        if (provider.isEmpty()) {
            throw new IllegalArgumentException("provider must not be empty");
        }
        if (workingDirectory.isEmpty()) {
            throw new IllegalArgumentException("workingDirectory must not be empty");
        }
        if (iceReportDirectory.isEmpty()) {
            throw new IllegalArgumentException("iceReportDirectory must not be empty");
        }
        final Map<String, String> sorted = new TreeMap<>();
        for (final Map.Entry<String, String> entry : environment.entrySet()) {
            final String name = Objects.requireNonNull(entry.getKey(), "environment name");
            final String value = Objects.requireNonNull(entry.getValue(), "environment value");
            if (name.isEmpty()) {
                throw new IllegalArgumentException("environment name must not be empty");
            }
            sorted.put(name, value);
        }
        environment = Collections.unmodifiableMap(sorted);
    }
}
