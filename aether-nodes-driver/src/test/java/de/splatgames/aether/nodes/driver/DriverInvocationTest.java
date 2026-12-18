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

import de.splatgames.aether.nodes.control.Cancellation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable compiler-driver invocation snapshots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class DriverInvocationTest {

    @Test
    @DisplayName("captures documented process defaults")
    void capturesProcessDefaults() {
        final DriverInvocation invocation = DriverInvocation.builder(List.of("--version")).build();

        assertAll(
                () -> assertThat(invocation.arguments()).containsExactly("--version"),
                () -> assertThat(invocation.workingDirectory())
                        .isEqualTo(Path.of(System.getProperty("user.dir")).toAbsolutePath().normalize()),
                () -> assertThat(invocation.environment()).containsExactlyEntriesOf(
                        new java.util.TreeMap<>(System.getenv())),
                () -> assertThat(invocation.stdout()).isSameAs(System.out),
                () -> assertThat(invocation.stderr()).isSameAs(System.err),
                () -> assertThat(invocation.cancellation()).isSameAs(Cancellation.NONE),
                () -> assertThat(invocation.iceReportDirectory())
                        .isEqualTo(Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath().normalize()));
    }

    @Test
    @DisplayName("copies values and sorts the environment")
    void copiesValuesAndSortsEnvironment() {
        final List<String> arguments = new ArrayList<>(List.of("a"));
        final Map<String, String> environment = new LinkedHashMap<>();
        environment.put("Z", "last");
        environment.put("A", "first");
        final StringBuilder out = new StringBuilder();
        final StringBuilder err = new StringBuilder();
        final DriverInvocation invocation = DriverInvocation.builder(arguments)
                .workingDirectory(Path.of(".", "work", ".."))
                .environment(environment)
                .stdout(out)
                .stderr(err)
                .iceReportDirectory(Path.of(".", "reports", "..", "reports"))
                .build();
        arguments.add("later");
        environment.put("B", "later");

        assertAll(
                () -> assertThat(invocation.arguments()).containsExactly("a"),
                () -> assertThat(invocation.environment()).containsExactly(
                        Map.entry("A", "first"), Map.entry("Z", "last")),
                () -> assertThat(invocation.stdout()).isSameAs(out),
                () -> assertThat(invocation.stderr()).isSameAs(err),
                () -> assertThat(invocation.workingDirectory()).isAbsolute().isNormalized(),
                () -> assertThat(invocation.iceReportDirectory()).isAbsolute().isNormalized(),
                () -> assertThat(invocation.toString()).contains("arguments=1").doesNotContain("[a]"));
    }

    @Test
    @DisplayName("toBuilder preserves all values and remains independent")
    void toBuilderPreservesAllValues() {
        final DriverInvocation first = DriverInvocation.builder(List.of("one"))
                .environment(Map.of("B", "2", "A", "1"))
                .build();
        final DriverInvocation second = first.toBuilder().build();

        assertAll(
                () -> assertThat(second.arguments()).isEqualTo(first.arguments()),
                () -> assertThat(second.workingDirectory()).isEqualTo(first.workingDirectory()),
                () -> assertThat(second.environment()).isEqualTo(first.environment()),
                () -> assertThat(second.stdout()).isSameAs(first.stdout()),
                () -> assertThat(second.stderr()).isSameAs(first.stderr()),
                () -> assertThat(second.cancellation()).isSameAs(first.cancellation()),
                () -> assertThat(second.iceReportDirectory()).isEqualTo(first.iceReportDirectory()));
    }

    @Test
    @DisplayName("rejects missing arguments and malformed environments")
    void rejectsInvalidInputs() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> DriverInvocation.builder(null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> DriverInvocation.builder(java.util.Arrays.asList("a", null))),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> DriverInvocation.builder(List.of()).environment(null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> DriverInvocation.builder(List.of()).environment(java.util.Collections.singletonMap(
                                null, "x"))),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> DriverInvocation.builder(List.of()).environment(java.util.Collections.singletonMap(
                                "X", null))),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> DriverInvocation.builder(List.of()).environment(Map.of("", "x"))));
    }
}
