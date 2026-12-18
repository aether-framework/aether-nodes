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

package de.splatgames.aether.nodes.emit.c;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

/**
 * Fuzzes canonical C name mapping and inverse recognition.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CNamesFuzzTest {

    @FuzzTest
    @DisplayName("mangled names are valid, non-reserved and canonically invertible")
    void mangleRoundTrips(@NotNull final FuzzedDataProvider data) {
        final String guest = data.consumeString(128);
        final String arbitrary = data.consumeRemainingAsString();
        final String mangled = CNames.mangle(guest);
        if (!CNames.isValidIdentifier(mangled) || CNames.isReserved(mangled)) {
            throw new AssertionError("mangled C name is invalid or reserved");
        }
        if (!guest.equals(CNames.demangle(mangled))) {
            throw new AssertionError("mangled C name did not round-trip");
        }
        final String decoded = CNames.demangle(arbitrary);
        if (decoded != null && !CNames.mangle(decoded).equals(arbitrary)) {
            throw new AssertionError("demangler accepted a non-canonical identifier");
        }
    }
}
