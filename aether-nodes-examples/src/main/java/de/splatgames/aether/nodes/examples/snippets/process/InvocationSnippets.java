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

package de.splatgames.aether.nodes.examples.snippets.process;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.render.HumanRenderer;
import de.splatgames.aether.nodes.process.toolchain.Invocation;
import de.splatgames.aether.nodes.process.toolchain.InvocationRunner;
import de.splatgames.aether.nodes.process.toolchain.ToolInstallation;
import de.splatgames.aether.nodes.process.toolchain.ToolResult;
import de.splatgames.aether.nodes.process.toolchain.diagnostic.DiagnosticParsers;
import de.splatgames.aether.nodes.process.toolchain.diagnostic.LocationMapper;
import de.splatgames.aether.nodes.process.toolchain.diagnostic.ParsedToolOutput;
import de.splatgames.aether.nodes.process.toolchain.diagnostic.PresumedNames;
import de.splatgames.aether.nodes.process.toolchain.diagnostic.ToolDiagnostic;
import de.splatgames.aether.nodes.process.toolchain.diagnostic.ToolLocation;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Supplies complete invocation, parsing and source-location mapping examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class InvocationSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private InvocationSnippets() {
    }

    /**
     * Compiles one source and classifies the external result without exceptions for tool failures.
     *
     * @param compiler discovered compiler installation
     * @param source source file passed to the compiler
     * @param object expected object-file output
     * @return stable summary of the resulting variant
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if the calling thread is interrupted
     */
    @NotNull
    public static String runTool(@NotNull final ToolInstallation compiler,
            @NotNull final Path source,
            @NotNull final Path object) {
        // @formatter:off
        // @start region="invokeExternalTool"
        final Invocation invocation = Invocation.builder(compiler)
                .arguments("-c", "-o", object.toString(), source.toString())
                .input(source)
                .output(object)
                .build();
        final ToolResult result = InvocationRunner.builder().build().run(invocation);
        return switch (result) {
            case ToolResult.Succeeded succeeded -> "built " + succeeded.outputs().size() + " file";
            case ToolResult.Failed failed -> "failed with " + failed.diagnostics().size() + " diagnostics";
            case ToolResult.Crashed crashed -> "crashed";
            case ToolResult.Unavailable unavailable -> "missing " + unavailable.kind();
        };
        // @end
        // @formatter:on
    }

    /**
     * Runs a generated-code tool invocation and renders its mapped guest diagnostic.
     *
     * @param tool the tool installation that emits one GNU-style diagnostic
     * @return the human-rendered mapped diagnostic
     * @throws IOException if rendering fails
     * @throws IllegalStateException if the tool does not report a failed invocation
     * @throws NullPointerException if {@code tool} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if the calling thread is interrupted
     */
    @NotNull
    public static String mappedToolFailure(@NotNull final ToolInstallation tool) throws IOException {
        Objects.requireNonNull(tool, "tool");
        // @formatter:off
        // @start region="mappedToolFailure"
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of(
                "guest.tiny", "let first = 1;\nlet answer = missing;\n"));
        final PresumedNames.Builder names = PresumedNames.builder();
        final String presumedName = names.register(unit);
        final LocationMapper mapper = LocationMapper.of(names.build(), sources, null, null, null);
        final Invocation invocation = Invocation.builder(tool)
                .arguments(presumedName)
                .generatedCode(true)
                .mapper(mapper)
                .build();
        final ToolResult result = InvocationRunner.builder().build().run(invocation);
        if (!(result instanceof ToolResult.Failed failed)) {
            throw new IllegalStateException("the fixture tool did not report a failure");
        }
        final StringBuilder rendered = new StringBuilder();
        for (final Diagnostic diagnostic : failed.diagnostics()) {
            HumanRenderer.forTesting().render(diagnostic, sources, rendered);
        }
        return rendered.toString();
        // @end
        // @formatter:on
    }

    /**
     * Parses ordinary GNU-style compiler standard error into typed values.
     *
     * @return severity, location and message summaries in tool order
     */
    @NotNull
    public static @Unmodifiable List<String> parseToolOutput() {
        final String stderr = """
                main.c:7:3: error: undeclared name
                main.c:8:3: warning: unused value
                """;
        // @formatter:off
        // @start region="parseToolOutput"
        final ParsedToolOutput output = DiagnosticParsers.gnuText().parse(stderr, null);
        final List<String> lines = new ArrayList<>();
        for (final ToolDiagnostic diagnostic : output.diagnostics()) {
            lines.add(diagnostic.severity() + " " + diagnostic.location() + " " + diagnostic.message());
        }
        return lines;
        // @end
        // @formatter:on
    }

    /**
     * Maps one opaque presumed source name back to the guest line it identifies.
     *
     * @return mapped guest span, or {@code null} when attribution fails
     */
    @Nullable
    public static Span mapLocation() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of(
                "example.ae", "let first = 1;\nlet value = 2;\n"));
        final int line = 2;
        // @formatter:off
        // @start region="mapLocation"
        final PresumedNames.Builder names = PresumedNames.builder();
        final String key = names.register(unit);
        final LocationMapper mapper = LocationMapper.of(names.build(), sources, null, null, null);
        return mapper.map(ToolLocation.of(key, line, 0, ToolLocation.ColumnKind.UNKNOWN));
        // @end
        // @formatter:on
    }
}
