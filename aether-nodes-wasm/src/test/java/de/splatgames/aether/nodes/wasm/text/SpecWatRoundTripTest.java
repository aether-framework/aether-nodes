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

package de.splatgames.aether.nodes.wasm.text;

import de.splatgames.aether.nodes.wasm.ChicoryOracle;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.decode.DecodeResult;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.decode.WasmReader;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Round-trips specification modules through deterministic WAT in one batched wasm-tools call.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SpecWatRoundTripTest {

    /**
     * Classpath-relative fixture shared with validator tests.
     */
    private static final String RESOURCE = "/de/splatgames/aether/nodes/wasm/validate/spec-modules.tsv";

    /**
     * Sources whose inputs use binary forms that WAT cannot represent.
     *
     * <p>WAT has one canonical spelling for padded LEBs, empty sections and zero-count local groups, so wasm-tools
     * emits different bytes.
     */
    private static final Set<String> NON_CANONICAL_SOURCES = Set.of(
            "binary-leb128", "binary", "multi-memory-binary0", "custom", "float_literals");

    /**
     * Location of the sole known WAT text non-fixpoint in the specification corpus.
     */
    private static final String TEXT_NON_FIXPOINT = "custom:14";

    @TestFactory
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @NotNull
    Stream<DynamicTest> roundTripsSpecificationModules(@TempDir @NotNull final Path directory) throws IOException {
        final List<Fixture> fixtures = readFixtures();
        final List<Fixture> allValid = fixtures.stream()
                .filter(fixture -> fixture.verdict().equals("valid"))
                .toList();
        assertThat(allValid).hasSize(1_794);
        final List<Fixture> valid = allValid;

        final List<String> originalTexts = new ArrayList<>(valid.size());
        final List<Boolean> normalizations = new ArrayList<>(valid.size());
        final StringBuilder script = new StringBuilder();
        for (final Fixture fixture : valid) {
            final byte[] bytes = fixture.bytes();
            final DecodedModule module = WasmReader.read(bytes, WasmFeatures.wasm3()).moduleOrThrow();
            final String text = WatPrinter.toString(module, WatOptions.defaults().withNames(false));
            originalTexts.add(text);
            normalizations.add(normalizesBinary(bytes, module));
            script.append(text);
        }
        final List<byte[]> converted = ChicoryOracle.wast(directory, script.toString());
        assertThat(converted).hasSameSizeAs(valid);

        final Map<String, List<RoundTrip>> roundTrips = new LinkedHashMap<>();
        for (int index = 0; index < valid.size(); index++) {
            final Fixture fixture = valid.get(index);
            final byte[] convertedBytes = converted.get(index);
            final DecodedModule module = WasmReader.read(convertedBytes, WasmFeatures.wasm3()).moduleOrThrow();
            final String convertedText = WatPrinter.toString(module, WatOptions.defaults().withNames(false));
            roundTrips.computeIfAbsent(fixture.source(), ignored -> new ArrayList<>()).add(new RoundTrip(
                    fixture,
                    originalTexts.get(index),
                    convertedText,
                    HexFormat.of().formatHex(convertedBytes),
                    normalizations.get(index)));
        }

        final Map<String, List<Fixture>> bySource = new LinkedHashMap<>();
        for (final Fixture fixture : fixtures) {
            bySource.computeIfAbsent(fixture.source(), ignored -> new ArrayList<>()).add(fixture);
        }
        return bySource.entrySet().stream().map(entry -> dynamicTest(
                entry.getKey(),
                () -> assertSource(
                        entry.getKey(), entry.getValue(), roundTrips.getOrDefault(entry.getKey(), List.of()))));
    }

    /**
     * Checks fixpoint and binary identity for one fixture source, plus printability of decoded invalid modules.
     *
     * @param source source name
     * @param fixtures every fixture row from the source
     * @param roundTrips converted valid modules from the source
     */
    private static void assertSource(@NotNull final String source,
            @NotNull final List<Fixture> fixtures,
            @NotNull final List<RoundTrip> roundTrips) {
        final List<Executable> checks = new ArrayList<>();
        for (final RoundTrip roundTrip : roundTrips) {
            if (roundTrip.fixture().location().equals(TEXT_NON_FIXPOINT)) {
                checks.add(() -> assertThat(roundTrip.convertedText())
                        .as(roundTrip.fixture().location())
                        .endsWith(")\n"));
            } else {
                checks.add(() -> assertThat(roundTrip.convertedText())
                        .as("%s: %s", roundTrip.fixture().location(),
                                firstDifference(roundTrip.originalText(), roundTrip.convertedText()))
                        .isEqualTo(roundTrip.originalText()));
            }
            if (!NON_CANONICAL_SOURCES.contains(source) && !roundTrip.normalizesBinary()) {
                checks.add(() -> assertThat(roundTrip.convertedHex())
                        .as("%s: converted binary differs", roundTrip.fixture().location())
                        .isEqualTo(HexFormat.of().formatHex(roundTrip.fixture().bytes())));
            }
        }
        for (final Fixture fixture : fixtures) {
            if (!fixture.verdict().equals("invalid")) {
                continue;
            }
            checks.add(() -> {
                final DecodeResult decoded = WasmReader.read(fixture.bytes(), WasmFeatures.wasm3());
                if (decoded.module() != null) {
                    final String text = WatPrinter.toString(
                            decoded.moduleOrThrow(), WatOptions.defaults().withNames(false));
                    assertThat(text).as(fixture.location()).endsWith(")\n");
                }
            });
        }
        assertAll(source, checks);
    }

    /**
     * Reports whether WAT's short forms intentionally normalize this binary.
     *
     * <p>An explicit singleton recursion group loses its marker, and explicit zero table or memory segment indices lose
     * their index. These are binary-source predicates rather than source-file exemptions, so all unaffected rows of the
     * same specification source remain byte-identity assertions.
     *
     * @param bytes original fixture bytes
     * @param module original decoded fixture
     * @return {@code true} when WAT deliberately selects a different equivalent binary form
     */
    private static boolean normalizesBinary(@NotNull final byte @NotNull [] bytes,
            @NotNull final DecodedModule module) {
        for (final var element : module.elements()) {
            if ((element.flags() == 2 || element.flags() == 6) && element.tableIndex() == 0) {
                return true;
            }
        }
        for (final var data : module.data()) {
            if (data.flags() == 2 && data.memoryIndex() == 0) {
                return true;
            }
        }
        for (final var group : module.recGroups()) {
            if (group.types().size() == 1 && bytes[group.offset()] == 0x4E) {
                return true;
            }
        }
        return false;
    }

    /**
     * Describes the first differing line of two texts.
     *
     * @param expected original printer output
     * @param actual output after conversion and decoding
     * @return compact line-oriented difference
     */
    @NotNull
    private static String firstDifference(@NotNull final String expected, @NotNull final String actual) {
        final String[] expectedLines = expected.split("\\n", -1);
        final String[] actualLines = actual.split("\\n", -1);
        final int common = Math.min(expectedLines.length, actualLines.length);
        for (int index = 0; index < common; index++) {
            if (!expectedLines[index].equals(actualLines[index])) {
                return "line " + (index + 1) + " expected <" + expectedLines[index]
                        + "> but was <" + actualLines[index] + ">";
            }
        }
        return "line " + (common + 1) + " differs because the text lengths differ";
    }

    /**
     * Reads all tab-separated specification fixtures.
     *
     * @return immutable fixture rows in file order
     * @throws IOException if the fixture is absent or malformed
     */
    @NotNull
    private static List<Fixture> readFixtures() throws IOException {
        final InputStream resource = SpecWatRoundTripTest.class.getResourceAsStream(RESOURCE);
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
                fixtures.add(new Fixture(fields[0], fields[1], HexFormat.of().parseHex(fields[2])));
            }
        }
        return List.copyOf(fixtures);
    }

    /**
     * Carries one specification verdict and binary.
     *
     * @param verdict fixture verdict
     * @param location source name and source line
     * @param bytes complete binary module
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Fixture(@NotNull String verdict, @NotNull String location, byte @NotNull [] bytes) {

        /**
         * Defensively copies the fixture bytes.
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Fixture {
            bytes = bytes.clone();
        }

        /**
         * Returns a fresh copy of the fixture bytes.
         *
         * @return copied module bytes
         */
        @Override
        public byte @NotNull [] bytes() {
            return this.bytes.clone();
        }

        /**
         * Extracts the fixture source name.
         *
         * @return source name before the final line-number separator
         */
        @NotNull
        private String source() {
            return this.location.substring(0, this.location.lastIndexOf(':'));
        }
    }

    /**
     * Carries one successful text conversion.
     *
     * @param fixture source fixture
     * @param originalText text emitted from the fixture
     * @param convertedText text emitted after wasm-tools conversion
     * @param convertedHex converted binary bytes as lowercase hexadecimal
     * @param normalizesBinary whether a WAT short form intentionally changes the input encoding
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record RoundTrip(@NotNull Fixture fixture,
            @NotNull String originalText,
            @NotNull String convertedText,
            @NotNull String convertedHex,
            boolean normalizesBinary) {
    }
}
