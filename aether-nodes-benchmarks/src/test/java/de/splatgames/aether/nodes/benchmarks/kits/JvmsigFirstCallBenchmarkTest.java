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

package de.splatgames.aether.nodes.benchmarks.kits;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the deterministic return values of first-call benchmark operations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class JvmsigFirstCallBenchmarkTest {

    @Test
    @DisplayName("returns the pinned kit and JDK texts")
    void returnsThePinnedTexts() {
        final JvmsigFirstCallBenchmark benchmark = new JvmsigFirstCallBenchmark();

        assertAll(
                () -> assertThat(benchmark.kitDescriptor()).isEqualTo("(Ljava/lang/String;[I)V"),
                () -> assertThat(benchmark.kitGenericSignature()).isEqualTo(
                        "<T:Ljava/lang/Object;>(Ljava/util/Map<Ljava/lang/String;"
                                + "Ljava/util/List<+TT;>;>;[I)V"),
                () -> assertThat(benchmark.jdkOfDescriptor()).isEqualTo("(Ljava/lang/String;[I)V"));
    }
}
