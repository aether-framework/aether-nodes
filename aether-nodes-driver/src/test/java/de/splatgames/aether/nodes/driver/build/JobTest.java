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

package de.splatgames.aether.nodes.driver.build;

import de.splatgames.aether.nodes.driver.input.UnitId;
import de.splatgames.aether.nodes.json.Json;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable job values and their deterministic validation rules.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JobTest {

    @Test
    @DisplayName("job variants snapshot collections and expose their components")
    void snapshotsValues() {
        final UnitId first = new UnitId("r", "a");
        final UnitId second = new UnitId("r", "b");
        final List<String> dependencies = new ArrayList<>(List.of("a", "b"));
        final Job.Scan scan = new Job.Scan("scan", first, List.of());
        final Job.Compile compile = new Job.Compile("compile", List.of(first, second), dependencies);
        final Job.Package packageJob = new Job.Package("package", "jar", List.of("compile"));
        final Job.External external = new Job.External("external", "tool", Json.parse("{\"x\":1}"), List.of("package"));
        dependencies.clear();

        assertAll(
                () -> assertThat(scan.unit()).isEqualTo(first),
                () -> assertThat(compile.group()).containsExactly(first, second),
                () -> assertThat(compile.dependsOn()).containsExactly("a", "b"),
                () -> assertThat(packageJob.format()).isEqualTo("jar"),
                () -> assertThat(external.executor()).isEqualTo("tool"),
                () -> assertThat(external.toString())
                        .isEqualTo("External[id=external, executor=tool, dependsOn=1 jobs]"));
    }

    @Test
    @DisplayName("job validation rejects empty values, unordered collections, and self-dependencies")
    void rejectsInvalidValues() {
        final UnitId first = new UnitId("r", "a");
        final UnitId second = new UnitId("r", "b");

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Job.Scan("", first, List.of()))
                        .withMessage("id must not be empty"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Job.Compile("c", List.of(), List.of()))
                        .withMessage("group must not be empty"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Job.Compile("c", List.of(second, first), List.of()))
                        .withMessageContaining("group must be strictly ascending"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Job.Scan("c", first, List.of("b", "a")))
                        .withMessageContaining("dependsOn must be strictly ascending"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Job.Scan("c", first, List.of("c")))
                        .withMessage("job c depends on itself"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Job.Package("p", "", List.of()))
                        .withMessage("format must not be empty"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Job.External("e", "", Json.parse("null"), List.of()))
                        .withMessage("executor must not be empty"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Job.Scan("s", null, List.of()))
                        .withMessage("unit"));
    }

    @Test
    @DisplayName("equal JSON objects produce equal external-job hashes regardless of member order")
    void externalHashMatchesStructuralEquality() {
        final Job.External first = new Job.External(
                "e", "x", Json.parse("{\"a\":1,\"b\":2}"), List.of());
        final Job.External second = new Job.External(
                "e", "x", Json.parse("{\"b\":2,\"a\":1}"), List.of());

        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first.hashCode()).isEqualTo(second.hashCode()));
    }
}
