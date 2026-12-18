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

package de.splatgames.aether.nodes.examples.snippets.json;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Executes the JSON-RPC endpoint snippets and pins every documented branch result.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EndpointSnippetsTest {

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("the endpoint round-trip snippet returns its compact greeting JSON")
    void runsEndpointRoundTrip() throws Exception {
        assertEquals("\"hello Ada and Grace\"", EndpointSnippets.endpointRoundTrip());
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("the cancellation snippet observes local cancellation and the peer error")
    void runsCancellation() throws Exception {
        assertEquals("true -32800", EndpointSnippets.cancelOutgoing());
    }
}
