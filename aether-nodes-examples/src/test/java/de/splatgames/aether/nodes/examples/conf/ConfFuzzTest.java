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

package de.splatgames.aether.nodes.examples.conf;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.format.cst.FormatResult;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.testkit.diagnostic.DiagnosticInvariants;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Fuzzes physical parsing, checked diagnostics, verified formatting and meaning preservation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConfFuzzTest {

    @FuzzTest
    @DisplayName("bounded configuration text checks and formats without throwing or changing meaning")
    void checkAndFormatNeverThrow(@NotNull final FuzzedDataProvider data) {
        final String text = data.consumeRemainingAsString();
        if (text.length() > 4_096) {
            return;
        }
        final SyntaxTree tree = Objects.requireNonNull(ConfLanguage.LANGUAGE.parse("fuzz.conf", text).value());
        final FormatResult result = ConfFormatter.FORMATTER.format(tree);
        final String formatted = ConfFormatter.format("fuzz.conf", text);
        final ConfFixtures.Checked checked = ConfFixtures.check(text);

        assertEquals(text, tree.text());
        assertTrue(result.succeeded(), () -> "formatter problems: " + result.problems());
        assertEquals(formatted, ConfFormatter.format("fuzz.conf", formatted));
        DiagnosticInvariants.assertWellFormed(checked.diagnostics(), checked.sources());
        assertTrue(checked.render().isEmpty() || checked.render().endsWith("\n"));
        assertEquals(ConfFixtures.summary(text), ConfFixtures.summary(formatted));
    }
}
