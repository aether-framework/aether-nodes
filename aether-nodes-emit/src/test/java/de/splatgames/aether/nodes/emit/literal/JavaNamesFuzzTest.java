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

package de.splatgames.aether.nodes.emit.literal;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

/**
 * Fuzzes Java identifier validity, decoding and a paired injectivity witness.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JavaNamesFuzzTest {

    @FuzzTest
    @DisplayName("escaped Java identifiers are valid non-keywords and decode injectively")
    void identifierIsValidAndInjective(@NotNull final FuzzedDataProvider data) {
        final String input = data.consumeRemainingAsString();
        final String other = input + '\u0000';
        final String encoded = JavaNames.identifier(input);
        final String otherEncoded = JavaNames.identifier(other);

        if (!JavaNames.isValidIdentifier(encoded) || JavaNames.isKeyword(encoded)) {
            throw new AssertionError("escaped Java identifier is invalid or reserved");
        }
        if (!IdentifierEscaperTest.decode(encoded).equals(input)) {
            throw new AssertionError("escaped Java identifier did not decode to its input");
        }
        if (encoded.equals(otherEncoded)) {
            throw new AssertionError("distinct Java names collided");
        }
        if (!IdentifierEscaperTest.decode(otherEncoded).equals(other)) {
            throw new AssertionError("paired Java identifier did not decode to its input");
        }
    }
}
