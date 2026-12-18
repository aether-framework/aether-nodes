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

package de.splatgames.aether.nodes.driver.build.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.driver.build.UnitContext;
import de.splatgames.aether.nodes.driver.cli.ParsedOptions;
import de.splatgames.aether.nodes.driver.input.UnitId;
import de.splatgames.aether.nodes.driver.output.OutputKind;
import de.splatgames.aether.nodes.driver.output.OutputPath;
import de.splatgames.aether.nodes.driver.output.OutputSink;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.resource.EnvironmentValue;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Implements one compiler call's tracked, declared-dependency, and lifecycle-confined context.
 *
 * @param <I> interface type
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("RequireJavadocComplete")
final class RecordingUnitContext<I> implements UnitContext<I>, AutoCloseable {

    /**
     * Active unit id.
     */
    @NotNull
    private final UnitId unitId;

    /**
     * Active root source.
     */
    @NotNull
    private final SourceUnit source;

    /**
     * Shared source map.
     */
    @NotNull
    private final SourceMap sources;

    /**
     * Job collector.
     */
    @NotNull
    private final Diagnostics diagnostics;

    /**
     * Parsed options.
     */
    @NotNull
    private final ParsedOptions options;

    /**
     * Shared group output buffer.
     */
    @NotNull
    private final JobOutputs outputs;

    /**
     * Build cancellation token.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Dependencies declared by this member.
     */
    @NotNull
    private final Set<UnitId> declaredDependencies;

    /**
     * Immutable members of the active compile group.
     */
    @NotNull
    private final Set<UnitId> group;

    /**
     * Interfaces currently available by unit.
     */
    @NotNull
    private final Map<UnitId, I> dependencies;

    /**
     * Recording resource resolver.
     */
    @NotNull
    private final ResourceResolver resources;

    /**
     * Whether the compiler call has ended.
     */
    private boolean closed;

    /**
     * Creates an active compiler context.
     *
     * @param unitId active unit id
     * @param source active source
     * @param sources shared source map
     * @param diagnostics job collector
     * @param options parsed options
     * @param outputs shared group outputs
     * @param cancellation build token
     * @param declaredDependencies immutable dependencies declared by this member
     * @param group immutable active compile-group members
     * @param dependencies interfaces currently available during this sequential compiler call
     * @param resources recording resource resolver
     * @throws NullPointerException if an argument is {@code null}
     */
    RecordingUnitContext(@NotNull final UnitId unitId,
            @NotNull final SourceUnit source,
            @NotNull final SourceMap sources,
            @NotNull final Diagnostics diagnostics,
            @NotNull final ParsedOptions options,
            @NotNull final JobOutputs outputs,
            @NotNull final Cancellation cancellation,
            @NotNull final Set<UnitId> declaredDependencies,
            @NotNull final Set<UnitId> group,
            @NotNull final Map<UnitId, I> dependencies,
            @NotNull final ResourceResolver resources) {
        this.unitId = Objects.requireNonNull(unitId, "unitId");
        this.source = Objects.requireNonNull(source, "source");
        this.sources = Objects.requireNonNull(sources, "sources");
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.options = Objects.requireNonNull(options, "options");
        this.outputs = Objects.requireNonNull(outputs, "outputs");
        this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
        this.declaredDependencies = Objects.requireNonNull(declaredDependencies, "declaredDependencies");
        this.group = Objects.requireNonNull(group, "group");
        this.dependencies = Objects.requireNonNull(dependencies, "dependencies");
        this.resources = Objects.requireNonNull(resources, "resources");
    }

    /**
     * Returns the stable identity of the active unit.
     *
     * @return active unit id
     * @throws IllegalStateException if the compiler call ended
     */
    @NotNull
    @Override
    public UnitId unitId() {
        this.ensureOpen();
        return this.unitId;
    }

    /**
     * Returns the active root source unit.
     *
     * @return loaded active source
     * @throws IllegalStateException if the compiler call ended
     */
    @NotNull
    @Override
    public SourceUnit source() {
        this.ensureOpen();
        return this.source;
    }

    /**
     * Returns the shared source map.
     *
     * @return source map containing the active root
     * @throws IllegalStateException if the compiler call ended
     */
    @NotNull
    @Override
    public SourceMap sources() {
        this.ensureOpen();
        return this.sources;
    }

    /**
     * Returns the private compile-job diagnostic collector.
     *
     * @return active job collector
     * @throws IllegalStateException if the compiler call ended
     */
    @NotNull
    @Override
    public Diagnostics diagnostics() {
        this.ensureOpen();
        return this.diagnostics;
    }

    /**
     * Returns the parsed invocation options.
     *
     * @return immutable options visible to the job
     * @throws IllegalStateException if the compiler call ended
     */
    @NotNull
    @Override
    public ParsedOptions options() {
        this.ensureOpen();
        return this.options;
    }

    /**
     * Returns the compile job's output buffer.
     *
     * @return active output sink
     * @throws IllegalStateException if the compiler call ended
     */
    @NotNull
    @Override
    public OutputSink outputs() {
        this.ensureOpen();
        return this.outputs;
    }

    /**
     * Returns the build cancellation token.
     *
     * @return token checked by proportional compiler work
     * @throws IllegalStateException if the compiler call ended
     */
    @NotNull
    @Override
    public Cancellation cancellation() {
        this.ensureOpen();
        return this.cancellation;
    }

    /**
     * Returns a decoded declared dependency interface when available.
     *
     * @param unit declared dependency or member of the active group
     * @return decoded interface, or {@code null} when unavailable
     * @throws NullPointerException if {@code unit} is {@code null}
     * @throws IllegalArgumentException if {@code unit} is not declared
     * @throws IllegalStateException if the compiler call ended
     */
    @Nullable
    @Override
    public I dependency(@NotNull final UnitId unit) {
        this.ensureOpen();
        Objects.requireNonNull(unit, "unit");
        if ((!this.group.contains(unit) || unit.equals(this.unitId))
                && !this.declaredDependencies.contains(unit)) {
            throw new IllegalArgumentException(
                    unit.toWire() + " is not a declared dependency of " + this.unitId.toWire());
        }
        return this.dependencies.get(unit);
    }

    /**
     * Returns the recording resource resolver.
     *
     * @return source-root-confined resolver
     * @throws IllegalStateException if the compiler call ended
     */
    @NotNull
    @Override
    public ResourceResolver resources() {
        this.ensureOpen();
        return this.resources;
    }

    /**
     * Returns and records one build environment value.
     *
     * @param name non-empty environment variable name
     * @return configured value, or {@code null} when absent
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is empty
     * @throws IllegalStateException if the compiler call ended or access is denied
     */
    @Nullable
    @Override
    public String environment(@NotNull final String name) {
        this.ensureOpen();
        final EnvironmentValue value = this.resources.environment(name);
        return switch (value) {
            case EnvironmentValue.Present present -> present.value();
            case EnvironmentValue.Absent _ -> null;
            case EnvironmentValue.Denied denied -> throw new IllegalStateException(
                    "build environment resolver denied access: " + denied.reason());
        };
    }

    /**
     * Classifies a path written through the output buffer.
     *
     * @param path written path
     * @param kind semantic artifact kind
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the path was not written
     * @throws IllegalStateException if the compiler call ended
     */
    @Override
    public void artifact(@NotNull final OutputPath path, @NotNull final OutputKind kind) {
        this.ensureOpen();
        this.outputs.artifact(path, kind);
    }

    /**
     * Marks every method unavailable after the compiler callback.
     */
    @Override
    public void close() {
        this.closed = true;
    }

    /**
     * Rejects use outside the compiler callback.
     *
     * @throws IllegalStateException if the context is closed
     */
    private void ensureOpen() {
        if (this.closed) {
            throw new IllegalStateException("unit context is closed");
        }
    }
}
