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

package de.splatgames.aether.nodes.examples.snippets.driver;

import de.splatgames.aether.nodes.driver.cache.ActionKey;
import de.splatgames.aether.nodes.driver.cache.BuildCache;
import de.splatgames.aether.nodes.driver.cache.BuildCacheFactory;
import de.splatgames.aether.nodes.driver.cache.CacheEntry;
import de.splatgames.aether.nodes.driver.cache.CacheWrite;
import de.splatgames.aether.nodes.driver.cache.Digest;
import de.splatgames.aether.nodes.driver.cache.KeyContributor;
import de.splatgames.aether.nodes.driver.cache.KeyWriter;
import de.splatgames.aether.nodes.driver.cli.OptionSet;
import de.splatgames.aether.nodes.driver.cli.StandardOptions;
import de.splatgames.aether.nodes.driver.output.OutputKind;
import de.splatgames.aether.nodes.driver.output.OutputPath;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;

/**
 * Supplies complete build-cache and integration-key examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CacheSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private CacheSnippets() {
    }

    /**
     * Stores and replays one cached output.
     *
     * @param cache open cache owned by the caller
     * @return compiled text, {@code missing}, or {@code miss}
     * @throws IOException if storage fails
     */
    @NotNull
    public static String cacheRoundTrip(@NotNull final BuildCache cache) throws IOException {
        // @formatter:off
        // @start region="cacheRoundTrip"
        final ActionKey key = KeyWriter.start("example/compile/v1")
                .put("unit", "src:main.calc")
                .finish();
        final OutputPath path = OutputPath.of("main.txt");
        final byte[] output = "compiled\n".getBytes(StandardCharsets.UTF_8);
        final byte[] diagnostics = new byte[0];
        final CacheEntry entry = CacheEntry.builder()
                .output(path, Digest.of(output))
                .artifact(path, OutputKind.OTHER)
                .diagnosticsDigest(Digest.of(diagnostics))
                .build();
        cache.put(key, CacheWrite.of(entry, Map.of(
                Digest.of(output), output,
                Digest.of(diagnostics), diagnostics)));
        if (cache.get(key) instanceof BuildCache.Hit hit) {
            final byte[] bytes = cache.blob(hit.entry().outputs().get(path));
            return bytes == null ? "missing" : new String(bytes, StandardCharsets.UTF_8);
        }
        return "miss";
        // @end
        // @formatter:on
    }

    /**
     * Contributes a stable target triple and returns the finished key digest.
     *
     * @return lower-case SHA-256 text
     * @throws Exception if the contributor rejects the write
     */
    @NotNull
    public static String contributeKeyMaterial() throws Exception {
        // @formatter:off
        // @start region="contributeKeyMaterial"
        final KeyContributor contributor = (options, key) ->
                key.put("example/target-triple", "x86_64-unknown-linux-gnu");
        final KeyWriter key = KeyWriter.start("example/compile/v1");
        contributor.contribute(OptionSet.standard().defaults(), key);
        return key.finish().digest().toHex();
        // @end
        // @formatter:on
    }

    /**
     * Opens a standard relative cache directory and reports its empty counters.
     *
     * @param workingDirectory build working directory
     * @return initial cache statistics
     * @throws IOException if the cache cannot be opened
     */
    @NotNull
    public static String openStandardCache(@NotNull final Path workingDirectory) throws IOException {
        // @formatter:off
        // @start region="openStandardCache"
        try (BuildCache cache = BuildCacheFactory.standard().open(OptionSet.standard()
                .defaults()
                .with(StandardOptions.CACHE_DIR, Path.of("build-cache")), workingDirectory)) {
            return cache.stats().toString();
        }
        // @end
        // @formatter:on
    }
}
