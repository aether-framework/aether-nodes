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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies build-plan topology validation and stable text rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BuildPlanTest {

    @Test
    @DisplayName("renders the documented plan format and escapes structural ASCII")
    void rendersGoldenPlan() {
        final UnitId first = new UnitId("src", "a.calc");
        final UnitId second = new UnitId("src", "b c.calc");
        final BuildPlan plan = new BuildPlan(List.of(
                new Job.Scan("scan:src:a.calc", first, List.of()),
                new Job.Scan("scan:src:b c.calc", second, List.of()),
                new Job.Compile("compile:src:b c.calc", List.of(second), List.of()),
                new Job.Compile(
                        "compile:src:a.calc", List.of(first), List.of("compile:src:b c.calc")),
                new Job.Package(
                        "package:jar",
                        "jar",
                        List.of("compile:src:a.calc", "compile:src:b c.calc"))));

        assertAll(
                () -> assertThat(plan.render()).isEqualTo("""
                        plan v1
                        scan:src:a.calc scan units=src:a.calc
                        scan:src:b%20c.calc scan units=src:b%20c.calc
                        compile:src:b%20c.calc compile units=src:b%20c.calc
                        compile:src:a.calc compile units=src:a.calc deps=compile:src:b%20c.calc
                        package:jar package format=jar deps=compile:src:a.calc,compile:src:b%20c.calc
                        """),
                () -> assertThat(plan.toString()).isEqualTo("BuildPlan[jobs=5]"));
    }

    @Test
    @DisplayName("snapshots jobs and rejects duplicate or forward dependency ids")
    void validatesTopology() {
        final UnitId unit = new UnitId("r", "u");
        final List<Job> mutable = new ArrayList<>();
        mutable.add(new Job.Scan("a", unit, List.of()));
        final BuildPlan plan = new BuildPlan(mutable);
        mutable.clear();

        assertAll(
                () -> assertThat(plan.jobs()).hasSize(1),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new BuildPlan(List.of(
                                new Job.Scan("a", unit, List.of()),
                                new Job.Scan("a", unit, List.of()))))
                        .withMessage("duplicate job id a"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new BuildPlan(List.of(
                                new Job.Compile("b", List.of(unit), List.of("a")),
                                new Job.Scan("a", unit, List.of()))))
                        .withMessage("job b depends on a, which does not precede it"));
    }
}
