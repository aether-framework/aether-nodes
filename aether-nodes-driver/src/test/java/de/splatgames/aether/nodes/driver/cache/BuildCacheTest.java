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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies public build-cache factories and lookup values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BuildCacheTest {

    @Test
    @DisplayName("static factories validate their arguments and create independent caches")
    void validatesStaticFactories() {
        final BuildCache first = BuildCache.disabled();
        final BuildCache second = BuildCache.disabled();
        try {
            assertAll(
                    () -> assertThat(first).isNotSameAs(second),
                    () -> assertThatIllegalArgumentException()
                            .isThrownBy(() -> BuildCache.inMemory(-1L))
                            .withMessage("maxBytes must not be negative: -1"),
                    () -> assertThatNullPointerException()
                            .isThrownBy(() -> BuildCache.onDisk(null, CachePolicy.defaults())),
                    () -> assertThatNullPointerException()
                            .isThrownBy(() -> BuildCache.onDisk(java.nio.file.Path.of("cache"), null)));
        } finally {
            first.close();
            second.close();
        }
    }

    @Test
    @DisplayName("lookup values reject null components")
    void lookupValuesRejectNull() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new BuildCache.Hit(null)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new BuildCache.Miss(null)),
                () -> assertThat(new BuildCache.Miss(new RebuildReason.NoEntry()).reason())
                        .isEqualTo(new RebuildReason.NoEntry()));
    }
}
