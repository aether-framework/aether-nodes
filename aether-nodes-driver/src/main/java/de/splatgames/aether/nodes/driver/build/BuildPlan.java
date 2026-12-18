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
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Holds a complete build job graph in deterministic topological order.
 *
 * <p>Every prerequisite names a unique job earlier in the list. The plan therefore needs no validation before
 * execution and renders identically for identical logical inputs. Values are immutable and thread-safe.
 *
 * @param jobs jobs in deterministic topological order
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Job
 */
public record BuildPlan(@NotNull @Unmodifiable List<Job> jobs) {

    /**
     * Upper-case hexadecimal digits used by the portable plan escaping.
     */
    @NotNull
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    /**
     * Snapshots and validates the topological job order.
     *
     * @throws NullPointerException if {@code jobs} or an element is {@code null}
     * @throws IllegalArgumentException if an id is duplicated or a prerequisite does not precede its job
     */
    @SuppressWarnings("RequireJavadocComplete")
    public BuildPlan {
        jobs = List.copyOf(Objects.requireNonNull(jobs, "jobs"));
        final Set<String> preceding = new HashSet<>();
        for (final Job job : jobs) {
            Objects.requireNonNull(job, "job");
            if (!preceding.add(job.id())) {
                throw new IllegalArgumentException("duplicate job id " + job.id());
            }
            for (final String dependency : job.dependsOn()) {
                if (!preceding.contains(dependency)) {
                    throw new IllegalArgumentException(
                            "job " + job.id() + " depends on " + dependency + ", which does not precede it");
                }
            }
        }
    }

    /**
     * Renders the stable version-one plan format.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=renderPlan :
     * final UnitId main = new UnitId("src", "main.calc");
     * final BuildPlan plan = new BuildPlan(List.of(
     *         new Job.Scan("scan:src:main.calc", main, List.of()),
     *         new Job.Compile(
     *                 "compile:src:main.calc",
     *                 List.of(main),
     *                 List.of("scan:src:main.calc"))));
     * return plan.render();
     * }
     * <!-- @formatter:on -->
     *
     * <p>Percent signs, spaces, commas, equals signs, ASCII control characters, and DEL are percent-escaped with
     * upper-case hexadecimal digits. External payloads and machine-specific root directories are not rendered. The walk
     * is linear in the number of jobs, units, prerequisites, and rendered characters.
     *
     * @return plan text ending in a line feed
     */
    @NotNull
    public String render() {
        final StringBuilder result = new StringBuilder("plan v1\n");
        for (final Job job : this.jobs) {
            appendEscaped(result, job.id());
            switch (job) {
                case Job.Scan scan -> {
                    result.append(" scan units=");
                    appendEscaped(result, scan.unit().toWire());
                }
                case Job.Compile compile -> {
                    result.append(" compile units=");
                    appendUnits(result, compile.group());
                }
                case Job.Package packageJob -> {
                    result.append(" package format=");
                    appendEscaped(result, packageJob.format());
                }
                case Job.External external -> {
                    result.append(" external executor=");
                    appendEscaped(result, external.executor());
                }
            }
            if (!job.dependsOn().isEmpty()) {
                result.append(" deps=");
                appendStrings(result, job.dependsOn());
            }
            result.append('\n');
        }
        return result.toString();
    }

    /**
     * Returns a bounded summary without rendering the complete graph.
     *
     * @return job count
     */
    @NotNull
    @Override
    public String toString() {
        return "BuildPlan[jobs=" + this.jobs.size() + "]";
    }

    /**
     * Appends unit wire ids with comma separators.
     *
     * @param out destination
     * @param units sorted units
     */
    private static void appendUnits(@NotNull final StringBuilder out, @NotNull final List<UnitId> units) {
        for (int index = 0; index < units.size(); index++) {
            if (index != 0) {
                out.append(',');
            }
            appendEscaped(out, units.get(index).toWire());
        }
    }

    /**
     * Appends escaped strings with comma separators.
     *
     * @param out destination
     * @param values sorted values
     */
    private static void appendStrings(@NotNull final StringBuilder out, @NotNull final List<String> values) {
        for (int index = 0; index < values.size(); index++) {
            if (index != 0) {
                out.append(',');
            }
            appendEscaped(out, values.get(index));
        }
    }

    /**
     * Appends one portable escaped plan token.
     *
     * @param out destination
     * @param value token text
     */
    private static void appendEscaped(@NotNull final StringBuilder out, @NotNull final String value) {
        for (int index = 0; index < value.length(); index++) {
            final char character = value.charAt(index);
            if (character == '%' || character == ' ' || character == ',' || character == '='
                    || character < 0x20 || character == 0x7F) {
                out.append('%').append(HEX[character >>> 4]).append(HEX[character & 0x0F]);
            } else {
                out.append(character);
            }
        }
    }
}
