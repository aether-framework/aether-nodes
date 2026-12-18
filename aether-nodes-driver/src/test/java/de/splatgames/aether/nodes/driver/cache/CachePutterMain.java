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

import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;

/**
 * Exercises concurrent process puts for {@link DiskBuildCacheConcurrencyTest}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CachePutterMain {

    /**
     * Shared action key material.
     */
    private static final byte[] KEY_BYTES = "shared-process-key".getBytes(StandardCharsets.UTF_8);

    /**
     * Shared blob content, deliberately identical in every process.
     */
    private static final byte[] BLOB_BYTES = "shared-process-result".getBytes(StandardCharsets.UTF_8);

    /**
     * Prevents construction of the process entry point.
     */
    private CachePutterMain() {
    }

    /**
     * Repeatedly puts, gets, and reads one shared cache entry.
     *
     * @param args cache root and positive iteration count
     * @throws Exception if setup, storage, lookup, or content validation fails
     */
    public static void main(@NotNull final String @NotNull ... args) throws Exception {
        if (args.length != 2) {
            throw new IllegalArgumentException("expected cache root and iteration count");
        }
        final Path root = Path.of(args[0]);
        final int iterations = Integer.parseInt(args[1]);
        final ActionKey key = new ActionKey(Digest.of(KEY_BYTES));
        final Digest digest = Digest.of(BLOB_BYTES);
        final CacheEntry entry = CacheEntry.builder().diagnosticsDigest(digest).build();
        final CacheWrite write = CacheWrite.of(entry, Map.of(digest, BLOB_BYTES));
        try (BuildCache cache = BuildCache.onDisk(root, CachePolicy.defaults())) {
            for (int iteration = 0; iteration < iterations; iteration++) {
                cache.put(key, write);
                if (!(cache.get(key) instanceof BuildCache.Hit hit) || !hit.entry().equals(entry)) {
                    throw new AssertionError("shared action lookup missed");
                }
                if (!java.util.Arrays.equals(cache.blob(digest), BLOB_BYTES)) {
                    throw new AssertionError("shared blob differs");
                }
            }
        }
        System.out.println("ok");
    }
}
