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

package de.splatgames.aether.nodes.wasm.validate;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.wasm.WasmCodes;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.decode.DecodeResult;
import de.splatgames.aether.nodes.wasm.decode.WasmProblem;
import de.splatgames.aether.nodes.wasm.decode.WasmReader;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

/**
 * Checks decoded binaries extracted from the WebAssembly specification test suite.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SpecValidationFixtureTest {

    /**
     * Classpath-relative committed fixture.
     */
    private static final String RESOURCE = "/de/splatgames/aether/nodes/wasm/validate/spec-modules.tsv";

    @TestFactory
    @NotNull
    Stream<DynamicTest> validatesSpecificationModules() throws IOException {
        final List<Fixture> fixtures = readFixtures();
        assertThat(fixtures).filteredOn(fixture -> fixture.verdict().equals("valid")).hasSize(1_794);
        assertThat(fixtures).filteredOn(fixture -> fixture.verdict().equals("invalid")).hasSize(2_575);
        assertThat(fixtures).filteredOn(fixture -> fixture.verdict().equals("malformed")).hasSize(708);

        final Map<String, List<Fixture>> bySource = new LinkedHashMap<>();
        for (final Fixture fixture : fixtures) {
            final int colon = fixture.location().lastIndexOf(':');
            final String source = fixture.location().substring(0, colon);
            bySource.computeIfAbsent(source, ignored -> new ArrayList<>()).add(fixture);
        }
        return bySource.entrySet().stream()
                .map(entry -> dynamicTest(entry.getKey(), () -> validateSource(entry.getValue())));
    }

    /**
     * Validates every fixture from one source and reports all disagreements together.
     */
    private static void validateSource(@NotNull final List<Fixture> fixtures) {
        final List<String> failures = new ArrayList<>();
        for (final Fixture fixture : fixtures) {
            final DecodeResult decoded = WasmReader.read(fixture.bytes(), WasmFeatures.wasm3());
            switch (fixture.verdict()) {
                case "valid" -> validateExpectedValid(fixture, decoded, failures);
                case "invalid" -> validateExpectedInvalid(fixture, decoded, failures);
                case "malformed" -> {
                    if (decoded.isSuccess()) {
                        failures.add(fixture.location() + " expected malformed but decoded successfully");
                    }
                }
                default -> failures.add(fixture.location() + " has unknown verdict " + fixture.verdict());
            }
        }
        assertThat(failures).isEmpty();
    }

    /**
     * Compares one expected-valid binary with decoder and validator outcomes.
     */
    private static void validateExpectedValid(@NotNull final Fixture fixture,
            @NotNull final DecodeResult decoded,
            @NotNull final List<String> failures) {
        if (!decoded.isSuccess()) {
            failures.add(fixture.location() + " expected valid but decoder returned " + decoded.problems());
            return;
        }
        final List<WasmProblem> problems = WasmValidator.validate(decoded.moduleOrThrow(), WasmFeatures.wasm3());
        if (problems.stream().anyMatch(problem -> problem.severity() == Severity.ERROR)) {
            failures.add(fixture.location() + " expected valid but validator returned " + problems);
        }
    }

    /**
     * Compares one expected-invalid binary with decoder and validator outcomes.
     */
    private static void validateExpectedInvalid(@NotNull final Fixture fixture,
            @NotNull final DecodeResult decoded,
            @NotNull final List<String> failures) {
        if (!decoded.isSuccess()) {
            failures.add(
                    fixture.location() + " expected invalid (" + fixture.message()
                            + ") but decoder returned " + decoded.problems());
            return;
        }
        final List<WasmProblem> problems = WasmValidator.validate(decoded.moduleOrThrow(), WasmFeatures.wasm3());
        final List<WasmProblem> errors = problems.stream()
                .filter(problem -> problem.severity() == Severity.ERROR)
                .toList();
        if (errors.isEmpty()) {
            failures.add(
                    fixture.location() + " expected invalid (" + fixture.message()
                            + ") but validator returned " + problems);
            return;
        }
        if (errors.stream().anyMatch(problem -> problem.code() != WasmCodes.INVALID_CODE
                && problem.code() != WasmCodes.INVALID_MODULE)) {
            failures.add(fixture.location() + " returned an unexpected validation code: " + errors);
        }
    }

    /**
     * Reads and parses the committed tab-separated fixture.
     */
    @NotNull
    private static List<Fixture> readFixtures() throws IOException {
        final InputStream resource = SpecValidationFixtureTest.class.getResourceAsStream(RESOURCE);
        if (resource == null) {
            throw new IOException("missing fixture " + RESOURCE);
        }
        final List<Fixture> fixtures = new ArrayList<>(5_077);
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(resource, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                final String[] fields = line.split("\\t", -1);
                if (fields.length != 4) {
                    throw new IOException("invalid fixture row with " + fields.length + " fields");
                }
                fixtures.add(new Fixture(
                        fields[0],
                        fields[1],
                        HexFormat.of().parseHex(fields[2]),
                        fields[3]));
            }
        }
        return List.copyOf(fixtures);
    }

    /**
     * Carries one specification verdict and binary.
     *
     * @param verdict valid, invalid or malformed
     * @param location source and line
     * @param bytes binary module bytes
     * @param message specification's expected message
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Fixture(@NotNull String verdict,
            @NotNull String location,
            byte @NotNull [] bytes,
            @NotNull String message) {

        /**
         * Defensively copies retained binary bytes.
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Fixture {
            bytes = bytes.clone();
        }

        /**
         * Returns a defensive copy of the binary bytes.
         *
         * @return fresh module bytes
         */
        @Override
        public byte @NotNull [] bytes() {
            return this.bytes.clone();
        }
    }
}
