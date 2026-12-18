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

package de.splatgames.aether.nodes.examples.tiny;

import de.splatgames.aether.nodes.emit.c.CPrelude;
import de.splatgames.aether.nodes.testkit.corpus.GoldenDirectory;
import de.splatgames.aether.nodes.testkit.junit.AetherDynamicTests;
import de.splatgames.aether.nodes.wasm.binary.WasmBinary;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.decode.WasmReader;
import de.splatgames.aether.nodes.wasm.text.WatOptions;
import de.splatgames.aether.nodes.wasm.text.WatPrinter;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Runs the tiny corpus against portable-C, WebAssembly text and human-diagnostic snapshots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TinyGoldenTest {

    /**
     * Root of the committed tiny source corpus and adjacent snapshots.
     */
    @NotNull
    private static final Path CORPUS = Path.of("src/test/resources/examples/tiny");

    @TestFactory
    @DisplayName("tiny corpus inputs match C, WAT and diagnostic snapshots")
    @NotNull
    Stream<DynamicNode> golden() throws IOException {
        final Map<String, String> names = inputNames();
        final GoldenDirectory directory = GoldenDirectory.of(CORPUS, ".tiny")
                .snapshot("c", input -> cSnapshot(compile(names, input)))
                .snapshot("human", input -> compile(names, input).render())
                .snapshot("wat", input -> watSnapshot(compile(names, input)))
                .check((name, input) -> checkInput(name, input, names))
                .errorPredicate(input -> compile(names, input).diagnostics().hasErrors());
        return AetherDynamicTests.golden(directory);
    }

    @NotNull
    private static TinyCompiler.Compilation compile(@NotNull final Map<String, String> names,
                                                    @NotNull final String input) {
        final String name = names.get(input);
        if (name == null) {
            throw new AssertionError("corpus input has no source name");
        }
        return TinyCompiler.compile(name, input);
    }

    @NotNull
    private static String cSnapshot(@NotNull final TinyCompiler.Compilation compilation) {
        final String c = compilation.c();
        if (c == null) {
            return "<no output>\n";
        }
        final String prelude = CPrelude.standard().text();
        assertTrue(c.startsWith(prelude), "generated C must begin with the standard prelude");
        return c.substring(prelude.length());
    }

    @NotNull
    private static String watSnapshot(@NotNull final TinyCompiler.Compilation compilation) {
        final WasmBinary wasm = compilation.wasm();
        if (wasm == null) {
            return "<no output>\n";
        }
        return WatPrinter.toString(
                WasmReader.read(wasm.bytes(), WasmFeatures.wasm2()).moduleOrThrow(),
                WatOptions.defaults());
    }

    private static void checkInput(@NotNull final String name, @NotNull final String input,
                                   @NotNull final Map<String, String> names) {
        if (name.equals("ok/crlf.tiny")) {
            assertTrue(input.contains("\r\n"), "the CRLF corpus case must retain its line endings");
        }
        final String sourceName = names.get(input);
        assertNotNull(sourceName, "corpus input source name");
        for (int end = 0; end <= input.length(); end++) {
            assertNotNull(TinyCompiler.compile(sourceName, input.substring(0, end)));
        }
    }

    @NotNull
    private static Map<String, String> inputNames() throws IOException {
        final Map<String, String> result = new HashMap<>();
        try (Stream<Path> paths = Files.walk(CORPUS)) {
            for (final Path path : paths.filter(candidate -> candidate.toString().endsWith(".tiny")).toList()) {
                final String input = Files.readString(path, StandardCharsets.UTF_8);
                final String prior = result.put(input, path.getFileName().toString());
                if (prior != null) {
                    throw new AssertionError("golden inputs must be textually distinct: " + prior + " and " + path);
                }
            }
        }
        return Map.copyOf(result);
    }
}
