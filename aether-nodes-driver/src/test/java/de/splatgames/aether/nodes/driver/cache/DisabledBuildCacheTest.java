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
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the no-storage build-cache implementation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DisabledBuildCacheTest {

    @Test
    @DisplayName("disabled caches always miss with cache-disabled")
    void alwaysMissesWithCacheDisabled() {
        try (BuildCache cache = BuildCache.disabled()) {
            assertAll(
                    () -> assertThat(cache.get(key()))
                            .isEqualTo(new BuildCache.Miss(new RebuildReason.CacheDisabled())),
                    () -> assertThat(cache.blob(Digest.of(new byte[0]))).isNull(),
                    () -> assertThat(cache.stats()).isEqualTo(new CacheStats(0L, 1L, 0L, 0L)));
        }
    }

    @Test
    @DisplayName("disabled cache puts validate and discard content")
    void putStoresNothing() throws Exception {
        try (BuildCache cache = BuildCache.disabled()) {
            cache.get(key());
            cache.put(key(), write("value"));
            assertAll(
                    () -> assertThat(cache.blob(Digest.of("value".getBytes(
                            java.nio.charset.StandardCharsets.UTF_8)))).isNull(),
                    () -> assertThat(cache.stats()).isEqualTo(new CacheStats(0L, 1L, 0L, 0L)));
        }
    }

    @Test
    @DisplayName("close is idempotent and rejects later operations while preserving statistics")
    void obeysCloseRules() {
        final BuildCache cache = BuildCache.disabled();
        cache.get(key());
        cache.close();
        cache.close();
        assertAll(
                () -> assertThat(cache.stats()).isEqualTo(new CacheStats(0L, 1L, 0L, 0L)),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> cache.get(key()))
                        .withMessage("build cache is closed"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> cache.blob(Digest.of(new byte[0])))
                        .withMessage("build cache is closed"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> cache.put(key(), write("value")))
                        .withMessage("build cache is closed"));
    }

    /**
     * Returns a fixed action key.
     *
     * @return test key
     */
    @NotNull
    private static ActionKey key() {
        return new ActionKey(Digest.of("key".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    /**
     * Creates one single-blob write.
     *
     * @param text blob content
     * @return validated write
     */
    @NotNull
    private static CacheWrite write(@NotNull final String text) {
        final byte[] bytes = text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        final Digest digest = Digest.of(bytes);
        final CacheEntry entry = CacheEntry.builder().diagnosticsDigest(digest).build();
        return CacheWrite.of(entry, Map.of(digest, bytes));
    }
}
