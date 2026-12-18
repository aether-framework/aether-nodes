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

package de.splatgames.aether.nodes.driver.internal;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.driver.input.UnitId;
import de.splatgames.aether.nodes.driver.output.OutputPath;
import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks that every UTF-16 string receives one consistent relative-path decision.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RelativePathFuzzTest {

    @FuzzTest
    void validate(@NotNull final byte @NotNull [] data) {
        final byte[] even = Arrays.copyOf(data, data.length & ~1);
        final String value = new String(even, StandardCharsets.UTF_16BE);
        final boolean unitValid = acceptsUnit(value);
        final boolean outputValid = acceptsOutput(value);
        assertThat(outputValid).isEqualTo(unitValid);
        if (unitValid) {
            final UnitId unit = new UnitId("r", value);
            assertThat(UnitId.parse(unit.toWire())).isEqualTo(unit);
            assertThat(OutputPath.of(value).value()).isEqualTo(value);
        }
    }

    /**
     * Converts a unit-path validation result to a boolean for comparison.
     *
     * @param value candidate path
     * @return whether the unit identity accepts the path
     */
    private static boolean acceptsUnit(@NotNull final String value) {
        try {
            new UnitId("r", value);
            return true;
        } catch (final IllegalArgumentException _) {
            return false;
        }
    }

    /**
     * Converts an output-path validation result to a boolean for comparison.
     *
     * @param value candidate path
     * @return whether the output identity accepts the path
     */
    private static boolean acceptsOutput(@NotNull final String value) {
        try {
            OutputPath.of(value);
            return true;
        } catch (final IllegalArgumentException _) {
            return false;
        }
    }
}
