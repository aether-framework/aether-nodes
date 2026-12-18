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

package de.splatgames.aether.nodes.examples.snippets.runtime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies the literal outcomes of the standard-capability JavaDoc snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CapabilitySnippetsTest {

    @Test
    @DisplayName("the standard-capability snippet produces its documented literal result")
    void standardCapabilitiesProduceDocumentedResult() {
        assertEquals("ok 5", CapabilitySnippets.grantStandardCapabilities());
    }

    @Test
    @DisplayName("the seeded-random snippet produces its documented literal result")
    void seededRandomProducesDocumentedResult() {
        assertEquals("-4767286540954276203 7 0.1599103928769201", CapabilitySnippets.seededGuestRandom());
    }
}
