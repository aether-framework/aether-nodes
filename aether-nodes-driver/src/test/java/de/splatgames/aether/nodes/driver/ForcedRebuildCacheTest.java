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

package de.splatgames.aether.nodes.driver;

import de.splatgames.aether.nodes.driver.build.RebuildReason;
import de.splatgames.aether.nodes.driver.cache.ActionKey;
import de.splatgames.aether.nodes.driver.cache.BuildCache;
import de.splatgames.aether.nodes.driver.cache.CacheEntry;
import de.splatgames.aether.nodes.driver.cache.CacheWrite;
import de.splatgames.aether.nodes.driver.cache.Digest;
import de.splatgames.aether.nodes.driver.cache.KeyWriter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies forced misses and delegation for clean builds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class ForcedRebuildCacheTest {

    @Test
    @DisplayName("always misses while delegating writes, blobs, statistics and close")
    void forcesMissesAndDelegates() throws IOException {
        final BuildCache delegate = BuildCache.inMemory(0L);
        final ForcedRebuildCache cache = new ForcedRebuildCache(delegate);
        final ActionKey key = KeyWriter.start("test/action/v1").put("input", "x").finish();
        final byte[] bytes = "diagnostic".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        final Digest digest = Digest.of(bytes);
        final CacheEntry entry = CacheEntry.builder().diagnosticsDigest(digest).build();
        final CacheWrite write = CacheWrite.of(entry, Map.of(digest, bytes));

        cache.put(key, write);
        final BuildCache.Lookup lookup = cache.get(key);

        assertAll(
                () -> assertThat(lookup).isInstanceOf(BuildCache.Miss.class),
                () -> assertThat(((BuildCache.Miss) lookup).reason()).isInstanceOf(RebuildReason.Forced.class),
                () -> assertThat(cache.blob(digest)).containsExactly(bytes),
                () -> assertThat(cache.stats().puts()).isEqualTo(1L));

        cache.close();
        assertThatIllegalStateException().isThrownBy(() -> cache.blob(digest));
    }
}
