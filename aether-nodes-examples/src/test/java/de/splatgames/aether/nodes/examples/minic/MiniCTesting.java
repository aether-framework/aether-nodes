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

package de.splatgames.aether.nodes.examples.minic;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.preprocess.token.ExpandedTokens;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * Supplies deterministic source-map, include and diagnostic conveniences for MiniC tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MiniCTesting {

    /**
     * Directory containing committed include fixtures.
     */
    @NotNull
    private static final Path INCLUDE_DIRECTORY = Path.of("src/test/resources/examples/minic/include");

    /**
     * Prevents construction of the fixture holder.
     */
    private MiniCTesting() {
    }

    /**
     * Parses one root with a fresh source map and in-memory includes.
     *
     * @param frontEnd configured front end
     * @param name root file name
     * @param text complete root source
     * @param headers absolute include paths and contents
     * @param diagnostics open diagnostic collector
     * @return completed preprocessing and parse result
     */
    @NotNull
    static MiniCFrontEnd.Parsed parse(@NotNull final MiniCFrontEnd frontEnd,
            @NotNull final String name,
            @NotNull final String text,
            @NotNull final Map<String, String> headers,
            @NotNull final Diagnostics diagnostics) {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(
                SourceText.of(name, text), ResourceId.parse("mem:/" + name));
        final PreprocessRequest request = PreprocessRequest.of(root, diagnostics)
                .withResolver(ResourceResolvers.inMemory(headers));
        return frontEnd.parse(request);
    }

    /**
     * Joins non-EOF expanded spellings with one ASCII space.
     *
     * @param tokens expanded significant rows
     * @return deterministic normalized spelling sequence
     */
    @NotNull
    static String spellings(@NotNull final ExpandedTokens tokens) {
        final StringBuilder result = new StringBuilder();
        for (int index = 0; index < tokens.size() - 1; index++) {
            if (index > 0) {
                result.append(' ');
            }
            result.append(tokens.text(index));
        }
        return result.toString();
    }

    /**
     * Extracts one code id per diagnostic, preserving order and multiplicity.
     *
     * @param diagnostics immutable diagnostics
     * @return immutable ordered code-id list
     */
    @NotNull
    static List<String> codes(@NotNull final DiagnosticList diagnostics) {
        return diagnostics.all().stream()
                .map(Diagnostic::code)
                .map(code -> Objects.requireNonNull(code, "code").id())
                .toList();
    }

    /**
     * Loads committed include fixtures in file-name order.
     *
     * @return unmodifiable absolute include paths and UTF-8 contents
     * @throws IOException if the fixture directory cannot be read
     */
    @NotNull
    static Map<String, String> headers() throws IOException {
        final LinkedHashMap<String, String> result = new LinkedHashMap<>();
        try (Stream<Path> paths = Files.list(INCLUDE_DIRECTORY)) {
            for (final Path path : paths.filter(Files::isRegularFile).sorted().toList()) {
                result.put('/' + path.getFileName().toString(), Files.readString(path, StandardCharsets.UTF_8));
            }
        }
        return Map.copyOf(result);
    }
}
