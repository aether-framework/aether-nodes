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

package de.splatgames.aether.nodes.examples.calc;

import de.splatgames.aether.nodes.LanguageResult;
import de.splatgames.aether.nodes.testkit.corpus.GoldenDirectory;
import de.splatgames.aether.nodes.testkit.junit.AetherDynamicTests;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.TestFactory;

import java.nio.file.Path;
import java.util.stream.Stream;

/**
 * Runs calculator corpus inputs against committed value, status and diagnostic snapshots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CalculatorGoldenTest {

    @TestFactory
    @DisplayName("calculator golden inputs match their committed outputs and every prefix is total")
    @NotNull
    Stream<DynamicNode> golden() {
        final GoldenDirectory directory = GoldenDirectory.of(
                        Path.of("src/test/resources/examples/calc"), ".calc")
                .snapshot("out", input -> render(Calculator.evaluate(input)))
                .check((name, input) -> parseEveryPrefix(input))
                .errorPredicate(input -> Calculator.evaluate(input).hasErrors());
        return AetherDynamicTests.golden(directory);
    }

    /**
     * Formats the complete calculator result for stable corpus snapshots.
     *
     * @param result the finished value result
     * @return value, status and diagnostics
     */
    @NotNull
    private static String render(@NotNull final LanguageResult<Long> result) {
        return "value: " + result.value() + "\nstatus: " + result.status() + "\n" + result.render();
    }

    /**
     * Parses every UTF-16 prefix so truncation at any position remains total.
     *
     * @param input the complete corpus input
     */
    private static void parseEveryPrefix(@NotNull final String input) {
        for (int end = 0; end <= input.length(); end++) {
            Calculator.evaluate(input.substring(0, end));
        }
    }
}
