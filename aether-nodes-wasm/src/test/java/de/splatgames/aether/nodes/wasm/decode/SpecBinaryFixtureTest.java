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

package de.splatgames.aether.nodes.wasm.decode;

import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.function.Executable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Replays the binary forms from the licensed WebAssembly specification fixtures.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SpecBinaryFixtureTest {

    /**
     * Decodes one dynamic test per fixture while pinning how many forms the reader extracted.
     *
     * @return dynamic tests in fixture order
     */
    @TestFactory
    @NotNull
    Stream<DynamicTest> specificationBinaryFormsMatchMalformedness() {
        return fixtures().stream().map(fixture -> DynamicTest.dynamicTest(
                fixture.file(),
                () -> checkFixture(fixture)));
    }

    /**
     * Checks extraction counts and every module verdict in one fixture.
     *
     * @param fixture expected fixture inventory
     * @throws IOException if the committed fixture cannot be read
     */
    private static void checkFixture(@NotNull final Fixture fixture) throws IOException {
        final List<WastBinaryModules.BinaryModule> modules = WastBinaryModules.read(fixture.file());
        final long malformed = modules.stream().filter(WastBinaryModules.BinaryModule::malformed).count();
        final long accepted = modules.size() - malformed;
        final List<Executable> checks = new ArrayList<>(modules.size() + 2);
        checks.add(() -> assertThat(accepted).as("accepted binary forms").isEqualTo(fixture.accepted()));
        checks.add(() -> assertThat(malformed).as("malformed binary forms").isEqualTo(fixture.malformed()));
        for (final WastBinaryModules.BinaryModule module : modules) {
            checks.add(() -> checkModule(fixture.file(), module));
        }
        assertAll(fixture.file(), checks);
    }

    /**
     * Checks one specification verdict with line and assertion text as failure context.
     *
     * @param file fixture file name
     * @param module extracted binary form
     */
    private static void checkModule(@NotNull final String file,
                                    @NotNull final WastBinaryModules.BinaryModule module) {
        final String context = file + ':' + module.line() + " " + module.expectedText();
        final DecodeResult result = WasmReader.read(module.bytes(), WasmFeatures.wasm3());
        if (module.malformed()) {
            assertAll(
                    context,
                    () -> assertThat(result.module()).as(context).isNull(),
                    () -> assertThat(result.problems()).as(context).hasSize(1),
                    () -> assertThat(result.findError()).as(context).isNotNull());
        } else {
            assertAll(
                    context,
                    () -> assertThat(result.module()).as(context).isNotNull(),
                    () -> assertThat(result.findError()).as(context).isNull());
        }
    }

    /**
     * Returns the literal binary-form inventory measured from each committed script.
     *
     * @return fixture expectations in stable order
     */
    @NotNull
    private static List<Fixture> fixtures() {
        return List.of(
                new Fixture("binary.wast", 20, 107),
                new Fixture("binary-leb128.wast", 33, 58),
                new Fixture("custom.wast", 3, 8),
                new Fixture("utf8-custom-section-id.wast", 0, 176),
                new Fixture("utf8-import-field.wast", 0, 176),
                new Fixture("utf8-import-module.wast", 0, 176),
                new Fixture("gc-binary-gc.wast", 0, 1),
                new Fixture("memory64-binary_leb128_64.wast", 1, 1),
                new Fixture("multi-memory-binary0.wast", 5, 2),
                new Fixture("align.wast", 5, 2),
                new Fixture("data.wast", 5, 0),
                new Fixture("elem.wast", 20, 0),
                new Fixture("global.wast", 0, 4));
    }

    /**
     * Pins one fixture's extracted binary-form counts.
     *
     * @param file fixture file name
     * @param accepted forms expected to pass binary decoding
     * @param malformed forms expected to fail binary decoding
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Fixture(@NotNull String file, long accepted, long malformed) {
    }
}
