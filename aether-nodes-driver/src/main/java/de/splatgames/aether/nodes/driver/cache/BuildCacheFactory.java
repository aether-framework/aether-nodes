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

package de.splatgames.aether.nodes.driver.cache;

import de.splatgames.aether.nodes.driver.cli.ParsedOptions;
import de.splatgames.aether.nodes.driver.cli.StandardOptions;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Objects;
import java.util.function.Function;

/**
 * Opens the build cache owned by one driver build.
 *
 * <p>The standard factory honors {@code --no-cache}, then {@code --cache-dir}, then the
 * {@code AETHER_NODES_CACHE} environment variable. Without a configured path it opens
 * {@code <workingDirectory>/.aether-nodes/cache}. Relative configured paths are resolved against the working directory.
 * Option sets that omit either standard cache key receive the corresponding default behavior.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=openStandardCache :
 * try (BuildCache cache = BuildCacheFactory.standard().open(OptionSet.standard()
 *         .defaults()
 *         .with(StandardOptions.CACHE_DIR, Path.of("build-cache")), workingDirectory)) {
 *     return cache.stats().toString();
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <p>A factory is called once per build. The returned cache belongs to that build and is closed by the driver. An
 * {@link IOException} means the driver should warn and continue without caching. Implementations can be called
 * concurrently for independent builds and must synchronize mutable state. Standard factories are immutable and
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@FunctionalInterface
public interface BuildCacheFactory {

    /**
     * Opens the cache for one build.
     *
     * @param options parsed build options
     * @param workingDirectory absolute build working directory
     * @return new cache owned by the build
     * @throws NullPointerException if an argument is {@code null}
     * @throws IOException if the cache cannot be configured or opened
     */
    @Blocking
    @NotNull
    BuildCache open(@NotNull final ParsedOptions options,
            @NotNull final Path workingDirectory) throws IOException;

    /**
     * Creates the standard cache resolver with default policy and the process environment.
     *
     * @return immutable thread-safe standard factory
     */
    @NotNull
    static BuildCacheFactory standard() {
        return standard(CachePolicy.defaults(), System::getenv);
    }

    /**
     * Creates the standard cache resolver with an explicit policy and environment lookup.
     *
     * <p>The environment function is called at most once per open and is not called when {@code --cache-dir} supplies a
     * path. It can therefore provide an immutable build-specific environment rather than consulting process globals.
     *
     * @param policy disk-cache policy
     * @param environment environment value lookup
     * @return immutable thread-safe standard factory
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static BuildCacheFactory standard(@NotNull final CachePolicy policy,
            @NotNull final Function<String, @Nullable String> environment) {
        Objects.requireNonNull(policy, "policy");
        Objects.requireNonNull(environment, "environment");
        return (options, workingDirectory) -> {
            Objects.requireNonNull(options, "options");
            Objects.requireNonNull(workingDirectory, "workingDirectory");
            if (options.optionSet().contains(StandardOptions.NO_CACHE)
                    && options.get(StandardOptions.NO_CACHE)) {
                return BuildCache.disabled();
            }
            Path configured = options.optionSet().contains(StandardOptions.CACHE_DIR)
                    ? options.find(StandardOptions.CACHE_DIR)
                    : null;
            if (configured == null) {
                final String value = environment.apply("AETHER_NODES_CACHE");
                if (value != null && !value.isEmpty()) {
                    try {
                        configured = Path.of(value);
                    } catch (final InvalidPathException failure) {
                        final FileSystemException converted = new FileSystemException(
                                value, null, "the path is not valid on this file system");
                        converted.initCause(failure);
                        throw converted;
                    }
                }
            }
            final Path selected = configured == null
                    ? workingDirectory.resolve(".aether-nodes").resolve("cache")
                    : configured;
            final Path resolved = selected.isAbsolute() ? selected : workingDirectory.resolve(selected);
            return BuildCache.onDisk(resolved, policy);
        };
    }
}
