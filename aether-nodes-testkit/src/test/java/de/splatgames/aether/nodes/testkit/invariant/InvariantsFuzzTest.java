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

package de.splatgames.aether.nodes.testkit.invariant;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.testkit.dump.Dumps;
import de.splatgames.aether.nodes.testkit.dump.TinyLanguage;
import de.splatgames.aether.nodes.testkit.fuzz.FuzzChecks;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.List;

/**
 * Uses the invariant suite as mutually reinforcing oracles over the tiny language.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class InvariantsFuzzTest {

    @FuzzTest
    @DisplayName("tiny-language parsing remains lossless, ranged, total, deterministic and well formed")
    void tinyLanguageInvariantsHold(@NotNull final FuzzedDataProvider data) {
        final String input = FuzzChecks.cap(data.consumeRemainingAsString(), 4_096);
        final List<Invariant<String>> invariants = List.of(
                Invariants.lossless(text -> TinyLanguage.parse(text).value()),
                Invariants.rangeConsistency(text -> TinyLanguage.parse(text).value()),
                Invariants.total(TinyLanguage::parse),
                Invariants.deterministic(text -> Dumps.parse(TinyLanguage.parse(text))),
                Invariants.diagnosticsWellFormed(text -> DiagnosticsOutput.of(TinyLanguage.parse(text))));

        FuzzChecks.check(input, invariants);
    }
}
