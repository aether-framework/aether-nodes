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

package de.splatgames.aether.nodes.preprocess.directive.internal;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Fuzzes the conditional stack against the independent reference and bounded range invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConditionalStackFuzzTest {

    /**
     * Relative directory containing named regression seeds.
     */
    private static final Path SEED_DIRECTORY = Path.of(
            "src/test/resources/de/splatgames/aether/nodes/preprocess/directive/internal/"
                    + "ConditionalStackFuzzTestInputs/matchesReference");

    @FuzzTest
    @DisplayName("bounded arbitrary scripts match the reference and preserve stack invariants")
    void matchesReference(@NotNull final FuzzedDataProvider data) {
        verify(data.consumeRemainingAsAsciiString());
    }

    @Test
    @DisplayName("named fuzz seeds replay their intended conditional shapes")
    void namedSeedsReachIntendedShapes() throws IOException {
        final SeedRun nested = run(readSeed("nested"));
        final SeedRun overflow = run(readSeed("overflow"));
        final SeedRun stray = run(readSeed("stray"));
        final SeedRun include = run(readSeed("include"));
        final SeedRun unterminated = run(readSeed("unterminated"));

        assertAllSeeds(nested, overflow, stray, include, unterminated);
    }

    /**
     * Compares both interpreters and applies all state and range invariants.
     *
     * @param scriptText the arbitrary compact script
     */
    private static void verify(@NotNull final String scriptText) {
        final SeedRun run = run(scriptText);
        if (!run.actual.equals(run.expected)) {
            fail("conditional fuzz mismatch for script " + scriptText
                    + "\nexpected: " + run.expected + "\nactual:   " + run.actual);
        }
        ConditionalStackPropertyTest.assertInvariants(scriptText, run.driver, run.actual);
    }

    /**
     * Runs both interpreters for one compact script.
     *
     * @param scriptText the compact script
     * @return the parsed script, completed driver, and both observations
     */
    @NotNull
    private static SeedRun run(@NotNull final String scriptText) {
        final ConditionalScript script = ConditionalScript.parse(scriptText);
        final ScriptDriver driver = new ScriptDriver(script);
        final Observation actual = driver.run();
        final Observation expected = ConditionalReference.observe(script);
        if (!actual.equals(expected)) {
            fail("conditional seed mismatch for script " + scriptText
                    + "\nexpected: " + expected + "\nactual:   " + actual);
        }
        ConditionalStackPropertyTest.assertInvariants(scriptText, driver, actual);
        return new SeedRun(script, driver, actual, expected);
    }

    /**
     * Asserts that each named seed exercised the shape encoded by its name.
     *
     * @param nested the nested-group seed run
     * @param overflow the overflow seed run
     * @param stray the stray-directive seed run
     * @param include the include-frame seed run
     * @param unterminated the unterminated-group seed run
     */
    private static void assertAllSeeds(@NotNull final SeedRun nested,
            @NotNull final SeedRun overflow,
            @NotNull final SeedRun stray,
            @NotNull final SeedRun include,
            @NotNull final SeedRun unterminated) {
        assertThat(nested.actual.activity()).hasSize(6);
        assertThat(overflow.actual.diagnostics()).anyMatch(value -> value.startsWith("AN0424@"));
        assertThat(stray.actual.diagnostics()).anyMatch(value -> value.startsWith("AN0421@"));
        assertThat(include.script.includeCount()).isEqualTo(2);
        assertThat(include.driver.enteredFrames()).isEqualTo(2);
        assertThat(unterminated.actual.diagnostics()).anyMatch(value -> value.startsWith("AN0423@"));
    }

    /**
     * Reads one UTF-8 named regression seed.
     *
     * @param name the seed file name
     * @return the exact compact script text
     * @throws IOException if the seed cannot be read
     */
    @NotNull
    private static String readSeed(@NotNull final String name) throws IOException {
        return Files.readString(SEED_DIRECTORY.resolve(name), StandardCharsets.UTF_8);
    }

    /**
     * Holds one seed's parsed input, completed driver, and compared observations.
     *
     * @param script the parsed bounded script
     * @param driver the completed stack driver
     * @param actual the stack observation
     * @param expected the independent observation
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record SeedRun(@NotNull ConditionalScript script,
            @NotNull ScriptDriver driver,
            @NotNull Observation actual,
            @NotNull Observation expected) {
    }
}
