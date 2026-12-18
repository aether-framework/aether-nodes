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

import de.splatgames.aether.nodes.driver.cli.OptionSet;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies output-target factory callbacks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class OutputTargetFactoryTest {

    @Test
    @DisplayName("a factory opens the output target it names")
    void opensTheTargetItNames(@NotNull @TempDir final Path directory) {
        final MemoryOutputTarget expected = OutputTarget.memory();
        final OutputTargetFactory factory = (options, workingDirectory) -> expected;
        try (OutputTarget actual = factory.open(OptionSet.standard().defaults(), directory)) {
            assertThat(actual).isSameAs(expected);
        }
    }
}
