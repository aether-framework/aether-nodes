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

package de.splatgames.aether.nodes.examples.snippets.testkit;

import de.splatgames.aether.nodes.testkit.fixture.FixtureAnnotation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies exact values documented by the compiled fixture snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("Fixture snippets")
class FixtureSnippetsTest {

    @Test
    @DisplayName("diagnostic records the annotation range, line and code")
    void parsesDiagnosticAnnotation() {
        final FixtureAnnotation annotation = FixtureSnippets.diagnostic();
        assertAll(
                () -> assertEquals("TextRange[start=6, end=6]", annotation.range().toString()),
                () -> assertEquals(2, annotation.fixtureLine()),
                () -> assertEquals("error", annotation.tag()),
                () -> assertEquals("PARSE_MISSING", annotation.code()));
    }

    @Test
    @DisplayName("multiFile selects the helper file text")
    void selectsHelperFile() {
        assertEquals("value = 42\n", FixtureSnippets.multiFile().text());
    }

    @Test
    @DisplayName("cursor records the selected value range")
    void recordsSelectionRange() {
        assertEquals("TextRange[start=5, end=10]", FixtureSnippets.cursor().range().toString());
    }
}
