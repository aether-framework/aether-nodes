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

import de.splatgames.aether.nodes.testkit.diagnostic.CodeSpaceVerifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the stable Mote diagnostic code space and packaged explanations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("Mote diagnostic codes")
final class MoteCodesTest {

    @Test
    @DisplayName("the MT declaration obeys verifier rules and its lock file")
    void verifiesCodeSpace() {
        CodeSpaceVerifier.assertValid(
                MoteCodes.class,
                Path.of("src/test/resources/aether-codes/MT/MoteCodes.codes"));
    }

    @Test
    @DisplayName("every Mote code has a packaged rich explanation")
    void packagesEveryExplanation() {
        for (final MoteCodes code : MoteCodes.values()) {
            final String explanation = Mote.explain(code.toString());
            assertNotNull(explanation);
            assertTrue(explanation.startsWith("# " + code));
            assertTrue(explanation.contains("## What it means"));
            assertTrue(explanation.contains("## How to fix it"));
        }
    }

    @Test
    @DisplayName("unknown and external codes are not resolved by the Mote registry")
    void ignoresUnknownAndExternalCodes() {
        assertNull(Mote.explain("MT9999"));
        assertNull(Mote.explain("AN0650"));
    }
}
