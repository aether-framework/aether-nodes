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

package de.splatgames.aether.nodes.query;

import de.splatgames.aether.nodes.pipeline.query.parity.CycleFixture;
import de.splatgames.aether.nodes.pipeline.query.parity.CycleParityFixtures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that the core test fixture artifact is available to query-module tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CoreTestJarTest {

    @Test
    @DisplayName("the core cycle parity fixtures are on the test class path")
    void coreCycleParityFixturesAreAvailable() {
        final List<CycleFixture> fixtures = CycleParityFixtures.all();

        assertAll(
                () -> assertThat(fixtures).hasSize(17),
                () -> assertThat(fixtures.getFirst().name()).isEqualTo("fixpoint self cycle"),
                () -> assertThat(fixtures.getLast().name()).isEqualTo("fail strategy unchanged"));
    }
}
