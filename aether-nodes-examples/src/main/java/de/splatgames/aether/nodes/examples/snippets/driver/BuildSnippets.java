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

package de.splatgames.aether.nodes.examples.snippets.driver;

import de.splatgames.aether.nodes.driver.build.BuildPlan;
import de.splatgames.aether.nodes.driver.build.InterfaceCodec;
import de.splatgames.aether.nodes.driver.build.InterfaceReader;
import de.splatgames.aether.nodes.driver.build.InterfaceWriter;
import de.splatgames.aether.nodes.driver.build.Job;
import de.splatgames.aether.nodes.driver.build.UnitCompiler;
import de.splatgames.aether.nodes.driver.build.UnitResult;
import de.splatgames.aether.nodes.driver.build.UnitScanner;
import de.splatgames.aether.nodes.driver.input.UnitId;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.SortedMap;
import java.util.SortedSet;

/**
 * Supplies complete compiler build-plan and service-provider examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class BuildSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private BuildSnippets() {
    }

    /**
     * Creates a compiler that writes and classifies one text output.
     *
     * @return unit compiler
     */
    @NotNull
    public static UnitCompiler<Void> unitCompiler() {
        // @formatter:off
        // @start region="unitCompiler"
        final UnitCompiler<Void> compiler = context -> {
            final de.splatgames.aether.nodes.driver.output.OutputPath output =
                    de.splatgames.aether.nodes.driver.output.OutputPath.of(context.unitId().path() + ".txt");
            context.outputs().writeString(output, context.source().text().asString());
            context.artifact(output, de.splatgames.aether.nodes.driver.output.OutputKind.SOURCE);
            return UnitResult.none();
        };
        return compiler;
        // @end
        // @formatter:on
    }

    /**
     * Creates a deterministic codec for a sorted name-to-signature map.
     *
     * @return interface codec
     */
    @NotNull
    public static InterfaceCodec<SortedMap<String, String>> interfaceCodec() {
        // @formatter:off
        // @start region="interfaceCodec"
        final InterfaceCodec<java.util.SortedMap<String, String>> codec = new InterfaceCodec<>() {
            @Override
            public void write(@NotNull final java.util.SortedMap<String, String> value,
                    @NotNull final InterfaceWriter out) {
                out.beginField("entries");
                out.writeSequence(value.sequencedEntrySet(), (writer, entry) -> {
                    writer.writeString(entry.getKey());
                    writer.writeString(entry.getValue());
                });
            }

            @NotNull
            @Override
            public java.util.SortedMap<String, String> read(@NotNull final InterfaceReader in) {
                in.expectField("entries");
                final java.util.SortedMap<String, String> result = new java.util.TreeMap<>();
                for (final java.util.Map.Entry<String, String> entry : in.readSequence(
                        reader -> java.util.Map.entry(reader.readString(), reader.readString()))) {
                    result.put(entry.getKey(), entry.getValue());
                }
                return java.util.Collections.unmodifiableSortedMap(result);
            }

            @Override
            public int formatVersion() {
                return 1;
            }
        };
        return codec;
        // @end
        // @formatter:on
    }

    /**
     * Renders a hand-built two-job plan.
     *
     * @return stable plan text
     */
    @NotNull
    public static String renderPlan() {
        // @formatter:off
        // @start region="renderPlan"
        final UnitId main = new UnitId("src", "main.calc");
        final BuildPlan plan = new BuildPlan(List.of(
                new Job.Scan("scan:src:main.calc", main, List.of()),
                new Job.Compile(
                        "compile:src:main.calc",
                        List.of(main),
                        List.of("scan:src:main.calc"))));
        return plan.render();
        // @end
        // @formatter:on
    }

    /**
     * Creates a scanner that resolves one dependency for each {@code import} line.
     *
     * @return unit scanner
     */
    @NotNull
    public static UnitScanner unitScanner() {
        // @formatter:off
        // @start region="unitScanner"
        final UnitScanner scanner = (unit, resolver, diagnostics) -> {
            final SortedSet<UnitId> dependencies = new java.util.TreeSet<>();
            for (final String line : unit.text().asString().lines().toList()) {
                if (!line.startsWith("import ")) {
                    continue;
                }
                final UnitId dependency = resolver.resolve(unit, line.substring("import ".length()));
                if (dependency != null) {
                    dependencies.add(dependency);
                }
            }
            return dependencies;
        };
        return scanner;
        // @end
        // @formatter:on
    }
}
