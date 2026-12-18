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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies exact results documented by the compiled source-text snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("Source-text snippets")
class SourceTextSnippetsTest {

    @Test
    @DisplayName("positions renders a one-based source location")
    void rendersPosition() {
        assertEquals("input.calc:2:3", SourceTextSnippets.location());
    }

    @Test
    @DisplayName("lineContents separates mixed line endings")
    void separatesLineContents() {
        assertEquals(List.of("alpha", "beta", "gamma", ""), SourceTextSnippets.lineContents());
    }

    @Test
    @DisplayName("columnUnits measures UTF-16, code points, UTF-8 and graphemes")
    void measuresColumnUnits() {
        assertArrayEquals(new int[]{4, 3, 6, 3}, SourceTextSnippets.columns());
    }

    @Test
    @DisplayName("positionEncoding round-trips the UTF-8 character offset")
    void roundTripsPositionEncoding() {
        assertEquals(5, SourceTextSnippets.roundTrip());
    }

    @Test
    @DisplayName("packedRanges sorts the shortest range at the shared start first")
    void sortsPackedRanges() {
        assertEquals("TextRange[start=2, end=3]", SourceTextSnippets.firstRange().toString());
    }
}
