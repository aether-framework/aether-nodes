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

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * Stores an immutable snapshot of one mojo's user-facing settings.
 *
 * <p>Incoming lists are copied and reject null elements. The snapshot is immutable and thread-safe; the execution path
 * never reads injected mojo fields after creating it.
 *
 * @param language selected language, or {@code null} for automatic selection
 * @param sourceDirectories configured source directories, empty for the goal default
 * @param includes include globs in declaration order
 * @param excludes exclude globs in declaration order
 * @param outputKind output layout and Maven registration kind
 * @param outputDirectory explicit output directory, or {@code null} for the kind default
 * @param arguments additional driver arguments in declaration order
 * @param cacheDirectory explicit cache directory, or {@code null} for the project default
 * @param failOnWarning whether warnings fail compilation
 * @param outputTimestamp Maven reproducible-build timestamp, or {@code null} when unset
 * @param verbose whether provider and driver argument details are logged
 * @param fork whether the driver runs in a fresh worker JVM
 * @param forkHeap worker-JVM maximum heap spelling
 * @author Erik Pförtner
 * @since 0.1.0
 */
record MojoSettings(@Nullable String language,
        @NotNull @Unmodifiable List<Path> sourceDirectories,
        @NotNull @Unmodifiable List<String> includes,
        @NotNull @Unmodifiable List<String> excludes,
        @NotNull OutputKindParameter outputKind,
        @Nullable Path outputDirectory,
        @NotNull @Unmodifiable List<String> arguments,
        @Nullable Path cacheDirectory,
        boolean failOnWarning,
        @Nullable String outputTimestamp,
        boolean verbose,
        boolean fork,
        @NotNull String forkHeap) {

    /**
     * Copies list components and rejects null mandatory components.
     *
     * @throws NullPointerException if a mandatory component or list element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    MojoSettings {
        sourceDirectories = List.copyOf(Objects.requireNonNull(sourceDirectories, "sourceDirectories"));
        includes = List.copyOf(Objects.requireNonNull(includes, "includes"));
        excludes = List.copyOf(Objects.requireNonNull(excludes, "excludes"));
        Objects.requireNonNull(outputKind, "outputKind");
        arguments = List.copyOf(Objects.requireNonNull(arguments, "arguments"));
        Objects.requireNonNull(forkHeap, "forkHeap");
    }
}
