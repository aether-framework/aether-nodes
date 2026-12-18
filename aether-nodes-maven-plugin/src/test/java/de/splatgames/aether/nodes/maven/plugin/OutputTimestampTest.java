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

package de.splatgames.aether.nodes.maven.plugin;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies Maven output timestamp normalization and rejection boundaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class OutputTimestampTest {

    @ParameterizedTest(name = "{0} becomes {1}")
    @MethodSource("acceptedTimestamps")
    @DisplayName("accepted timestamps normalize to literal epoch-second results")
    void normalizesAcceptedTimestamps(@Nullable final String input, @Nullable final String expected) {
        assertThat(OutputTimestamp.sourceDateEpoch(input)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "rejects {0}")
    @ValueSource(strings = {
        "9223372036854775808",
        "2026-01-01T00:00:00",
        "2026-01-01T00:00:00+0100",
        "-5",
        "+1",
        " 10",
        "1.5",
        "１２",
        "${project.build.outputTimestamp}"
    })
    @DisplayName("invalid timestamp forms fail with one actionable message")
    void rejectsInvalidTimestamps(@NotNull final String input) {
        assertThatThrownBy(() -> OutputTimestamp.sourceDateEpoch(input))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("invalid outputTimestamp \"" + input
                        + "\": expected epoch seconds or an ISO-8601 date-time with offset such as "
                        + "2026-01-01T00:00:00Z");
    }

    /**
     * Supplies the literal accepted timestamp conversion table.
     *
     * @return parameterized input and expected-value rows
     */
    @NotNull
    private static Stream<Arguments> acceptedTimestamps() {
        return Stream.of(
                Arguments.of(null, null),
                Arguments.of("", null),
                Arguments.of("a", null),
                Arguments.of("0", "0"),
                Arguments.of("10", "10"),
                Arguments.of("0010", "10"),
                Arguments.of("99999999999", "99999999999"),
                Arguments.of("9223372036854775807", "9223372036854775807"),
                Arguments.of("2026-01-01T00:00:00Z", "1767225600"),
                Arguments.of("2026-01-01T01:00:00+01:00", "1767225600"),
                Arguments.of("2026-01-01T00:00Z", "1767225600"),
                Arguments.of("2026-01-01t00:00:00z", "1767225600"),
                Arguments.of("2026-01-01T00:00:00.5Z", "1767225600"),
                Arguments.of("1969-12-31T23:59:59.5Z", "-1"),
                Arguments.of("1960-01-01T00:00:00Z", "-315619200"));
    }
}
