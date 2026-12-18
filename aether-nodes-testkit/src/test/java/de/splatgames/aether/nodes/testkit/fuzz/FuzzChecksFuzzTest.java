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

package de.splatgames.aether.nodes.testkit.fuzz;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.testkit.internal.Utf16Boundaries;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Exercises pair-safe fuzz-input capping over arbitrary provider strings.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FuzzChecksFuzzTest {

    @FuzzTest
    @DisplayName("capping always returns a bounded pair-safe prefix")
    void capNeverSplitsPairs(@NotNull final FuzzedDataProvider data) {
        final String input = data.consumeString(512);
        final int maximum = data.consumeInt(0, 600);

        final String result = FuzzChecks.cap(input, maximum);

        assertThat(result.length()).isLessThanOrEqualTo(maximum);
        assertThat(input.startsWith(result)).isTrue();
        assertThat(Utf16Boundaries.splitsSurrogatePair(input, result.length())).isFalse();
    }
}
