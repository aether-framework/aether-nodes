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

import de.splatgames.aether.nodes.driver.build.RebuildReason;
import de.splatgames.aether.nodes.driver.cli.OptionSet;
import de.splatgames.aether.nodes.driver.cli.ParsedOptions;
import de.splatgames.aether.nodes.driver.cli.StandardOptions;
import de.splatgames.aether.nodes.driver.internal.IoReasons;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIOException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies resolution precedence and failure conversion in the standard build-cache factory.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BuildCacheFactoryTest {

    @Test
    @DisplayName("no-cache returns a disabled cache before consulting the environment")
    void noCacheDisablesStorage(@NotNull @TempDir final Path workingDirectory) throws Exception {
        final Function<String, String> unexpectedEnvironment = _ -> {
            throw new AssertionError("environment must not be read");
        };
        final ParsedOptions options = OptionSet.standard().defaults().with(StandardOptions.NO_CACHE, true);
        try (BuildCache cache = BuildCacheFactory.standard(
                CachePolicy.defaults(), unexpectedEnvironment).open(options, workingDirectory)) {
            assertThat(cache.get(key()))
                    .isEqualTo(new BuildCache.Miss(new RebuildReason.CacheDisabled()));
        }
    }

    @Test
    @DisplayName("a relative command-line cache directory is resolved against the working directory")
    void commandLinePathWins(@NotNull @TempDir final Path workingDirectory) throws Exception {
        final Function<String, String> unexpectedEnvironment = _ -> {
            throw new AssertionError("environment must not be read");
        };
        final ParsedOptions options = OptionSet.standard().defaults()
                .with(StandardOptions.CACHE_DIR, Path.of("relative-cache"));
        try (BuildCache _ = BuildCacheFactory.standard(
                CachePolicy.defaults(), unexpectedEnvironment).open(options, workingDirectory)) {
            assertThat(Files.isRegularFile(workingDirectory.resolve("relative-cache/README"))).isTrue();
        }
    }

    @Test
    @DisplayName("a non-empty absolute environment value selects the cache directory once")
    void usesTheEnvironmentPath(@NotNull @TempDir final Path temporaryDirectory) throws Exception {
        final Path workingDirectory = temporaryDirectory.resolve("work");
        final Path cacheDirectory = temporaryDirectory.resolve("environment-cache").toAbsolutePath();
        Files.createDirectories(workingDirectory);
        final AtomicInteger calls = new AtomicInteger();
        final Function<String, String> environment = name -> {
            assertThat(name).isEqualTo("AETHER_NODES_CACHE");
            calls.incrementAndGet();
            return cacheDirectory.toString();
        };
        try (BuildCache _ = BuildCacheFactory.standard(
                CachePolicy.defaults(), environment).open(OptionSet.standard().defaults(), workingDirectory)) {
            assertAll(
                    () -> assertThat(Files.isRegularFile(cacheDirectory.resolve("README"))).isTrue(),
                    () -> assertThat(calls).hasValue(1));
        }
    }

    @Test
    @DisplayName("an empty environment value selects the default directory")
    void emptyEnvironmentUsesTheDefault(@NotNull @TempDir final Path workingDirectory) throws Exception {
        try (BuildCache _ = BuildCacheFactory.standard(
                CachePolicy.defaults(), _ -> "").open(OptionSet.standard().defaults(), workingDirectory)) {
            assertThat(Files.isRegularFile(
                    workingDirectory.resolve(".aether-nodes/cache/README"))).isTrue();
        }
    }

    @Test
    @DisplayName("an option set without cache keys uses the default directory")
    void omittedKeysUseDefaults(@NotNull @TempDir final Path workingDirectory) throws Exception {
        final ParsedOptions options = OptionSet.builder().build().defaults();
        try (BuildCache _ = BuildCacheFactory.standard(
                CachePolicy.defaults(), _ -> null).open(options, workingDirectory)) {
            assertThat(Files.isRegularFile(
                    workingDirectory.resolve(".aether-nodes/cache/README"))).isTrue();
        }
    }

    @Test
    @DisplayName("an invalid environment path becomes a path-free file-system failure")
    void invalidEnvironmentPathBecomesIOException(@NotNull @TempDir final Path workingDirectory) {
        final BuildCacheFactory factory = BuildCacheFactory.standard(CachePolicy.defaults(), _ -> "a\u0000b");
        assertThatIOException()
                .isThrownBy(() -> factory.open(OptionSet.standard().defaults(), workingDirectory))
                .satisfies(failure -> assertThat(IoReasons.of(failure))
                        .isEqualTo("the path is not valid on this file system"));
    }

    @Test
    @DisplayName("standard factory overloads reject null arguments")
    void rejectsNullArguments(@NotNull @TempDir final Path workingDirectory) {
        final BuildCacheFactory factory = BuildCacheFactory.standard(CachePolicy.defaults(), _ -> null);
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> BuildCacheFactory.standard(null, _ -> null)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> BuildCacheFactory.standard(CachePolicy.defaults(), null)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> factory.open(null, workingDirectory)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> factory.open(OptionSet.standard().defaults(), null)));
    }

    /**
     * Returns one deterministic action key.
     *
     * @return test action key
     */
    @NotNull
    private static ActionKey key() {
        return new ActionKey(Digest.of(new byte[0]));
    }
}
