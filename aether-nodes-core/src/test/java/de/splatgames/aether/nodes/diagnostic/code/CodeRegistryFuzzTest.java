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
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

/**
 * Fuzzes total registry lookup against membership and independent ASCII-folding invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CodeRegistryFuzzTest {

    /**
     * Numeric space supplying the folded fixture id.
     */
    @NotNull
    private static final CodeSpace NUMERIC_SPACE = CodeSpace.numeric("ZZ").build();

    /**
     * Identifier space supplying the exact fixture id.
     */
    @NotNull
    private static final CodeSpace IDENTIFIER_SPACE = CodeSpace.identifier("zz-kit").build();

    /**
     * Registry queried by every fuzz invocation.
     */
    @NotNull
    private static final CodeRegistry REGISTRY = CodeRegistry.builder()
            .add(NUMERIC_SPACE.declare("ZZ0001", Severity.ERROR, "numeric fixture"))
            .add(IDENTIFIER_SPACE.declare("zz-kit:BAD_PORT", Severity.ERROR, "identifier fixture"))
            .build();

    @FuzzTest
    @DisplayName("find never throws and only returns registered exact or ASCII-folded ids")
    void findNeverThrows(@NotNull final FuzzedDataProvider data) {
        final String query = data.consumeRemainingAsString();
        final DiagnosticCode found = REGISTRY.find(query);
        if (found == null) {
            return;
        }
        if (!REGISTRY.codes().contains(found)) {
            throw new AssertionError("find returned a code outside the registry");
        }
        if (!found.id().equals(query) && !found.id().equals(asciiUpperCase(query))) {
            throw new AssertionError("find returned a code unrelated to the query");
        }
    }

    /**
     * Converts lower-case ASCII letters without using locale-sensitive case conversion.
     *
     * @param value the fuzzed query
     * @return a string with lower-case ASCII letters converted to upper case
     */
    @NotNull
    private static String asciiUpperCase(@NotNull final String value) {
        final char[] characters = value.toCharArray();
        for (int index = 0; index < characters.length; index++) {
            final char character = characters[index];
            if (character >= 'a' && character <= 'z') {
                characters[index] = (char) (character - ('a' - 'A'));
            }
        }
        return new String(characters);
    }
}
