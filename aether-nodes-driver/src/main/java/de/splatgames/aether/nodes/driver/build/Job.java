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
import de.splatgames.aether.nodes.json.JsonBoolean;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Describes one immutable job in a compiler build plan.
 *
 * <p>Jobs are identified by a non-empty string and depend only on jobs that precede them in a {@link BuildPlan}. The
 * planner uses {@code scan:<unit>}, {@code compile:<first-unit>}, {@code package:<format>}, and
 * {@code external:<executor>:<index>} ids; manually assembled plans may use any non-empty id.
 *
 * <p>The permitted job kinds are frozen. Adding another permitted subtype would be a breaking change for exhaustive
 * switches. Values are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see BuildPlan
 */
public sealed interface Job permits Job.Scan, Job.Compile, Job.Package, Job.External {

    /**
     * Returns the identity unique within its plan.
     *
     * @return non-empty job id
     */
    @NotNull
    String id();

    /**
     * Returns prerequisite job ids in strict ascending order.
     *
     * @return immutable prerequisite list
     */
    @NotNull
    @Unmodifiable
    List<String> dependsOn();

    /**
     * Describes source loading and registration for one unit.
     *
     * @param id non-empty job id
     * @param unit unit scanned by the job
     * @param dependsOn prerequisite ids in strict ascending order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Scan(@NotNull String id,
            @NotNull UnitId unit,
            @NotNull @Unmodifiable List<String> dependsOn) implements Job {

        /**
         * Validates the identity, unit, and prerequisite order and snapshots the list.
         *
         * @throws NullPointerException if a component or prerequisite is {@code null}
         * @throws IllegalArgumentException if {@code id} is empty, prerequisites are not strictly ascending, or the job
         *                                  depends on itself
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Scan {
            requireId(id);
            Objects.requireNonNull(unit, "unit");
            dependsOn = copyDependencies(id, dependsOn);
        }
    }

    /**
     * Describes compilation of one strongly connected group of units.
     *
     * @param id non-empty job id
     * @param group non-empty unit list in strict natural order
     * @param dependsOn prerequisite ids in strict ascending order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Compile(@NotNull String id,
            @NotNull @Unmodifiable List<UnitId> group,
            @NotNull @Unmodifiable List<String> dependsOn) implements Job {

        /**
         * Validates the identity and deterministic orders and snapshots both lists.
         *
         * @throws NullPointerException if a component, unit, or prerequisite is {@code null}
         * @throws IllegalArgumentException if {@code id} is empty, {@code group} is empty or not strictly ascending,
         *                                  prerequisites are not strictly ascending, or the job depends on itself
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Compile {
            requireId(id);
            group = List.copyOf(Objects.requireNonNull(group, "group"));
            if (group.isEmpty()) {
                throw new IllegalArgumentException("group must not be empty");
            }
            UnitId previous = null;
            for (final UnitId unit : group) {
                Objects.requireNonNull(unit, "group element");
                if (previous != null && previous.compareTo(unit) >= 0) {
                    throw new IllegalArgumentException("group must be strictly ascending: " + group);
                }
                previous = unit;
            }
            dependsOn = copyDependencies(id, dependsOn);
        }
    }

    /**
     * Describes a packaging step over all committed compile outputs.
     *
     * @param id non-empty job id
     * @param format non-empty package format name
     * @param dependsOn prerequisite ids in strict ascending order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Package(@NotNull String id,
            @NotNull String format,
            @NotNull @Unmodifiable List<String> dependsOn) implements Job {

        /**
         * Validates textual components and prerequisite order and snapshots the list.
         *
         * @throws NullPointerException if a component or prerequisite is {@code null}
         * @throws IllegalArgumentException if {@code id} or {@code format} is empty, prerequisites are not strictly
         *                                  ascending, or the job depends on itself
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Package {
            requireId(id);
            requireText(format, "format");
            dependsOn = copyDependencies(id, dependsOn);
        }
    }

    /**
     * Describes a job delegated to a named {@link JobExecutor}.
     *
     * <p>The bounded string representation deliberately omits the payload. Equality retains the full immutable JSON
     * value. Values are immutable and thread-safe.
     *
     * @param id non-empty job id
     * @param executor non-empty executor name
     * @param payload immutable executor-specific payload
     * @param dependsOn prerequisite ids in strict ascending order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record External(@NotNull String id,
            @NotNull String executor,
            @NotNull JsonValue payload,
            @NotNull @Unmodifiable List<String> dependsOn) implements Job {

        /**
         * Validates textual components and prerequisite order and snapshots the list.
         *
         * @throws NullPointerException if a component or prerequisite is {@code null}
         * @throws IllegalArgumentException if {@code id} or {@code executor} is empty, prerequisites are not strictly
         *                                  ascending, or the job depends on itself
         */
        @SuppressWarnings("RequireJavadocComplete")
        public External {
            requireId(id);
            requireText(executor, "executor");
            Objects.requireNonNull(payload, "payload");
            dependsOn = copyDependencies(id, dependsOn);
        }

        /**
         * Compares every component, including the full JSON payload.
         *
         * @param other candidate value
         * @return whether all components are equal
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return other == this || other instanceof External external
                    && this.id.equals(external.id)
                    && this.executor.equals(external.executor)
                    && this.payload.equals(external.payload)
                    && this.dependsOn.equals(external.dependsOn);
        }

        /**
         * Hashes deterministic component spellings, avoiding identity hashes of JSON enum singletons.
         *
         * @return deterministic component hash
         */
        @Override
        public int hashCode() {
            int result = this.id.hashCode();
            result = 31 * result + this.executor.hashCode();
            result = 31 * result + payloadHash(this.payload);
            result = 31 * result + this.dependsOn.hashCode();
            return result;
        }

        /**
         * Hashes a root JSON primitive without inheriting singleton identity hashes.
         *
         * @param value immutable JSON value
         * @return deterministic structural hash
         */
        private static int payloadHash(@NotNull final JsonValue value) {
            return switch (value) {
                case JsonBoolean bool -> Boolean.hashCode(bool.value());
                case JsonNull _ -> 0;
                default -> value.hashCode();
            };
        }

        /**
         * Returns a bounded description without rendering the payload.
         *
         * @return id, executor, and prerequisite count
         */
        @NotNull
        @Override
        public String toString() {
            return "External[id=" + this.id + ", executor=" + this.executor + ", dependsOn="
                    + this.dependsOn.size() + " jobs]";
        }
    }

    /**
     * Copies and validates one prerequisite list.
     *
     * @param id owning job id
     * @param dependencies candidate prerequisite list
     * @return immutable validated copy
     * @throws NullPointerException if the list or an element is {@code null}
     * @throws IllegalArgumentException if values are not strictly ascending or one equals {@code id}
     */
    @NotNull
    private static List<String> copyDependencies(@NotNull final String id,
            @NotNull final List<String> dependencies) {
        final List<String> copy = List.copyOf(Objects.requireNonNull(dependencies, "dependsOn"));
        String previous = null;
        for (final String dependency : copy) {
            Objects.requireNonNull(dependency, "dependsOn element");
            if (id.equals(dependency)) {
                throw new IllegalArgumentException("job " + id + " depends on itself");
            }
            if (previous != null && previous.compareTo(dependency) >= 0) {
                throw new IllegalArgumentException("dependsOn must be strictly ascending: " + copy);
            }
            previous = dependency;
        }
        return copy;
    }

    /**
     * Validates a job id.
     *
     * @param id candidate id
     * @throws NullPointerException if {@code id} is {@code null}
     * @throws IllegalArgumentException if {@code id} is empty
     */
    private static void requireId(@NotNull final String id) {
        requireText(id, "id");
    }

    /**
     * Rejects absent and empty text.
     *
     * @param value candidate text
     * @param name parameter name
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code value} is empty
     */
    private static void requireText(@NotNull final String value, @NotNull final String name) {
        Objects.requireNonNull(value, name);
        if (value.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be empty");
        }
    }
}
