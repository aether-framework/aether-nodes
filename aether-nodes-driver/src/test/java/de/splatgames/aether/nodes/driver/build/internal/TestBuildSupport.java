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
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.driver.build.UnitCompiler;
import de.splatgames.aether.nodes.driver.cache.Digest;
import de.splatgames.aether.nodes.driver.cli.OptionSet;
import de.splatgames.aether.nodes.driver.input.ScanResult;
import de.splatgames.aether.nodes.driver.input.ScannedUnit;
import de.splatgames.aether.nodes.driver.input.SourceRoot;
import de.splatgames.aether.nodes.driver.input.UnitId;
import de.splatgames.aether.nodes.driver.output.MemoryOutputTarget;
import de.splatgames.aether.nodes.driver.output.OutputTarget;
import de.splatgames.aether.nodes.source.SourceMap;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Creates small deterministic source trees and runs complete internal sessions for build-engine tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TestBuildSupport {

    /**
     * Prevents construction of the fixture namespace.
     */
    private TestBuildSupport() {
    }

    /**
     * Writes source files in map iteration order and creates a single-root scan result.
     *
     * @param directory source root directory
     * @param sources relative path to text mappings in desired scan order
     * @return scan result over the written files
     * @throws IOException if a source file cannot be written
     */
    @NotNull
    static ScanResult scan(@NotNull final Path directory,
            @NotNull final Map<String, String> sources) throws IOException {
        Objects.requireNonNull(directory, "directory");
        Objects.requireNonNull(sources, "sources");
        final Path root = directory.toAbsolutePath().normalize();
        final List<ScannedUnit> units = new ArrayList<>(sources.size());
        for (final Map.Entry<String, String> entry : sources.entrySet()) {
            final String name = Objects.requireNonNull(entry.getKey(), "source path");
            final Path path = root.resolve(name);
            final Path parent = path.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(path, Objects.requireNonNull(entry.getValue(), "source text"));
            units.add(new ScannedUnit(new UnitId("src", name), path));
        }
        return new ScanResult(
                List.of(new SourceRoot("src", root, List.of(), List.of())),
                units,
                DiagnosticList.empty());
    }

    /**
     * Starts settings with stable test identity and standard option defaults.
     *
     * @param directory working directory
     * @param compiler compiler callback
     * @param <I> interface type
     * @return fresh settings builder
     */
    @NotNull
    static <I> BuildSettings.Builder<I> settings(@NotNull final Path directory,
            @NotNull final UnitCompiler<I> compiler) {
        return BuildSettings.builder(
                Objects.requireNonNull(compiler, "compiler"),
                OptionSet.standard().defaults(),
                Objects.requireNonNull(directory, "directory"),
                KeySalt.of("test-framework", "test-language", "1", Digest.of(new byte[]{1, 2, 3})));
    }

    /**
     * Plans and executes one build into a new memory target.
     *
     * @param settings build settings
     * @param scan input scan
     * @param <I> interface type
     * @return complete fixture result
     */
    @NotNull
    static <I> Run run(@NotNull final BuildSettings<I> settings, @NotNull final ScanResult scan) {
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(scan, "scan");
        final SourceMap sources = SourceMap.create();
        final Diagnostics diagnostics = Diagnostics.create();
        final MemoryOutputTarget target = OutputTarget.memory();
        final PlannedBuild planned;
        final ExecutionResult execution;
        try (BuildSession<I> session = BuildSession.open(settings)) {
            planned = session.plan(scan, sources, diagnostics, Cancellation.NONE);
            execution = session.execute(planned, target, diagnostics, Cancellation.NONE);
        }
        return new Run(planned, execution, diagnostics.snapshot(), target, sources);
    }

    /**
     * Carries observable state from one completed fixture build.
     *
     * @param planned planned build
     * @param execution execution result
     * @param diagnostics root diagnostics after execution
     * @param target committed memory target
     * @param sources build source map
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Run(@NotNull PlannedBuild planned,
            @NotNull ExecutionResult execution,
            @NotNull DiagnosticList diagnostics,
            @NotNull MemoryOutputTarget target,
            @NotNull SourceMap sources) {

        /**
         * Validates every fixture component.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Run {
            Objects.requireNonNull(planned, "planned");
            Objects.requireNonNull(execution, "execution");
            Objects.requireNonNull(diagnostics, "diagnostics");
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(sources, "sources");
        }
    }
}
