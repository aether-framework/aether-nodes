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
package de.splatgames.aether.nodes.examples.snippets.ide;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies literal return values from every compiled inlay hint snippet.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class InlayHintSnippetsTest {

    @Test
    @DisplayName("inlay hint snippets return their documented values")
    void snippetsReturnDocumentedValues() {
        assertAll(
                () -> assertEquals(List.of("5000 (5000)", "5002 (1)", "used 2 times"),
                        InlayHintSnippets.inlayHintProvider()),
                () -> assertEquals(List.of("InlayHint[TYPE at 9]", "InlayHint[OTHER at 19]",
                        "InlayHint[PARAMETER at 6]"), InlayHintSnippets.inlayHintForms()));
    }
}
