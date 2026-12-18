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

package de.splatgames.aether.nodes.examples.mote;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.LanguageResult;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.testkit.fuzz.FuzzChecks;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Timeout;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Fuzzes the complete Mote parse-check-evaluate path under deterministic bounds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("Mote fuzzing")
final class MoteFuzzTest {

    @FuzzTest
    @Timeout(60)
    @DisplayName("all bounded Mote strings stay lossless and return consistent outcomes")
    void runNeverThrows(@NotNull final FuzzedDataProvider data) {
        final String text = FuzzChecks.cap(data.consumeRemainingAsString(), 4_096);
        final LanguageResult<SyntaxTree> parsed = Mote.parse("fuzz.mote", text);
        final SyntaxTree tree = Objects.requireNonNull(parsed.value());
        final ExecutionLimits limits = ExecutionLimits.RESTRICTIVE
                .withMaxSteps(10_000L)
                .withDeadline(null);
        final MoteRunner.Outcome outcome = MoteRunner.run("fuzz.mote", text, limits);

        assertAll(
                () -> assertEquals(text, tree.text()),
                () -> assertTrue(outcome.rendered().isEmpty() || outcome.rendered().endsWith("\n")),
                () -> assertEquals(outcome.succeeded(), outcome.value() != null));
    }
}
