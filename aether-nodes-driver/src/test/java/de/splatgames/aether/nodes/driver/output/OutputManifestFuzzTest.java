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

package de.splatgames.aether.nodes.driver.output;

import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks that arbitrary metadata bytes never throw or expose an invalid cleanup path.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class OutputManifestFuzzTest {

    @FuzzTest
    void read(@NotNull final byte @NotNull [] data) {
        check(OutputManifest.parseManifest(data));
        check(OutputManifest.parseJournal(data));
    }

    @Test
    @DisplayName("the valid manifest seed exposes one portable path")
    void replaysValidManifest() {
        final byte[] bytes = "{\"version\":1,\"outputs\":{\"a\":{}}}"
                .getBytes(StandardCharsets.UTF_8);
        assertThat(OutputManifest.parseManifest(bytes).paths())
                .containsExactly(OutputPath.of("a"));
    }

    @Test
    @DisplayName("the torn journal seed is ignored without invalidating UTF-8")
    void replaysTornJournal() {
        final OutputManifest.Load load = OutputManifest.parseJournal("\"a".getBytes(StandardCharsets.UTF_8));
        assertThat(load.invalid()).isFalse();
        assertThat(load.paths()).isEmpty();
    }

    @Test
    @DisplayName("the array seed reaches invalid manifest root handling")
    void replaysArrayRoot() {
        assertThat(OutputManifest.parseManifest("[]".getBytes(StandardCharsets.UTF_8)).invalid()).isTrue();
    }

    /**
     * Revalidates every path returned from arbitrary bytes through the public value grammar.
     *
     * @param load parser result
     */
    private static void check(@NotNull final OutputManifest.Load load) {
        for (final OutputPath path : load.paths()) {
            assertThat(OutputPath.of(path.value())).isEqualTo(path);
        }
    }
}
