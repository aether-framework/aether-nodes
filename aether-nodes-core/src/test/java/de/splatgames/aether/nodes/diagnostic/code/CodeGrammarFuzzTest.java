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

package de.splatgames.aether.nodes.diagnostic.code;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.Severity;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

/**
 * Fuzzes allocation-free production grammars against regular-expression test oracles.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CodeGrammarFuzzTest {

    /**
     * Reference numeric grammar used only by the test oracle.
     */
    @NotNull
    private static final Pattern NUMERIC = Pattern.compile("^MC[0-9]{4}$");

    /**
     * Reference identifier grammar used only by the test oracle.
     */
    @NotNull
    private static final Pattern IDENTIFIER = Pattern.compile("^net-kit:[A-Z][A-Z0-9]*(_[A-Z0-9]+)*$");

    /**
     * Numeric space queried by every invocation.
     */
    @NotNull
    private static final CodeSpace NUMERIC_SPACE = CodeSpace.numeric("MC").build();

    /**
     * Identifier space queried by every invocation.
     */
    @NotNull
    private static final CodeSpace IDENTIFIER_SPACE = CodeSpace.identifier("net-kit").build();

    @FuzzTest
    @DisplayName("code space acceptance agrees with independent ASCII reference patterns")
    void acceptsAgreesWithReferenceGrammar(@NotNull final FuzzedDataProvider data) {
        final String id = data.consumeRemainingAsString();
        final boolean numericExpected = NUMERIC.matcher(id).matches() && !id.equals("MC0000");
        final boolean identifierExpected = IDENTIFIER.matcher(id).matches()
                && id.substring(Math.min(id.length(), "net-kit:".length())).length() <= 64;
        if (NUMERIC_SPACE.accepts(id) != numericExpected) {
            throw new AssertionError("numeric acceptance disagrees with the reference grammar");
        }
        if (IDENTIFIER_SPACE.accepts(id) != identifierExpected) {
            throw new AssertionError("identifier acceptance disagrees with the reference grammar");
        }
        if (numericExpected) {
            final DiagnosticCode code = NUMERIC_SPACE.declare(id, Severity.ERROR, "fuzz code");
            if (!NUMERIC_SPACE.accepts(code.id()) || !code.toString().equals(id)) {
                throw new AssertionError("declared numeric code did not round trip");
            }
        }
        if (identifierExpected) {
            final DiagnosticCode code = IDENTIFIER_SPACE.declare(id, Severity.ERROR, "fuzz code");
            if (!IDENTIFIER_SPACE.accepts(code.id()) || !code.toString().equals(id)) {
                throw new AssertionError("declared identifier code did not round trip");
            }
        }
    }
}
