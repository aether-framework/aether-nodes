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

package de.splatgames.aether.nodes.examples.snippets.preprocess;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies compiled pattern-macro JavaDoc examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PatternSnippetsTest {

    @Test
    @DisplayName("the vector-like rule emits brackets arguments and separators")
    void expandsPatternRule() {
        assertEquals(
                List.of("[", "a", ",", "b", ",", "c", "]"),
                PatternSnippets.patternMacroRule());
    }

    @Test
    @DisplayName("the parser fragment maps three significant tokens to the raw index after b")
    void adaptsParserFragment() {
        assertEquals(5, PatternSnippets.fragmentFromParser());
    }
}
