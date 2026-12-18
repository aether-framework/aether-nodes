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

package de.splatgames.aether.nodes.examples.snippets.core;

import de.splatgames.aether.nodes.testkit.Golden;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the values stated beside compiled record-tree snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RecordTreeSnippetsTest {

    @Test
    @DisplayName("record tree snippet comments match their returned values")
    void commentsMatchReturnedValues() {
        assertAll(
                () -> assertEquals(7L, RecordTreeSnippets.recordTreesSetup()),
                () -> assertEquals("""
                        Add
                          left: Num(value=1)
                          right: Neg
                            operand: Num(value=2)
                        """, RecordTreeSnippets.recordTreesDump()),
                () -> Golden.assertMatches(
                        Path.of("src/test/resources/examples/snippets/core/record-trees-dump.txt"),
                        RecordTreeSnippets.recordTreesDump()),
                () -> assertTrue(RecordTreeSnippets.recordTreesBuilder().toString()
                        .contains(RecordTreeSnippets.Span.class.getName())),
                () -> assertTrue(RecordTreeSnippets.recordTreesUnshare()),
                () -> assertEquals(new RecordTreeSnippets.Num(7), RecordTreeSnippets.strategyRules()),
                () -> assertTrue(RecordTreeSnippets.rewriterBottomUp()),
                () -> assertEquals(new RecordTreeSnippets.Num(5), RecordTreeSnippets.rewriterInnermost()),
                () -> assertFalse(RecordTreeSnippets.recordTreesBuilder().children(
                        new RecordTreeSnippets.Num(1)).iterator().hasNext()));
    }
}
