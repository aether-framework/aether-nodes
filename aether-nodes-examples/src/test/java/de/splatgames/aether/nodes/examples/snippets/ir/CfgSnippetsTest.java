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

package de.splatgames.aether.nodes.examples.snippets.ir;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies the values stated beside compiled CFG snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CfgSnippetsTest {

    @Test
    @DisplayName("snippet comments match the CFG values they return")
    void commentsMatchReturnedValues() {
        assertAll(
                () -> assertEquals(1, CfgSnippets.instructionSet()),
                () -> assertEquals(3, CfgSnippets.cfgBuild()),
                () -> assertEquals("MISSING_TERMINATOR", CfgSnippets.cfgVerify()),
                () -> assertEquals(1, CfgSnippets.cfgReport()),
                () -> assertEquals("""
                        bb0:
                          %0 = literal 7
                          return %0
                        """, CfgSnippets.cfgPrint()),
                () -> assertEquals("%1:false", CfgSnippets.cfgAlias()),
                () -> assertEquals("bb3:2", CfgSnippets.blockCall()));
    }
}
