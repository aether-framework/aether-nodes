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

import de.splatgames.aether.nodes.source.SourceLimit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies exact results documented by the compiled source-map snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("Source-map snippets")
class SourceMapSnippetsTest {

    @Test
    @DisplayName("lineage interns roots and records one include frame")
    void recordsLineage() {
        assertEquals("#0 #0 #1 included net.cfg (10 chars) 1", SourceMapSnippets.lineage());
    }

    @Test
    @DisplayName("spans extracts the selected source character")
    void extractsSpanText() {
        assertEquals("#0:4..5 *", SourceMapSnippets.spans());
    }

    @Test
    @DisplayName("resourceIds resolves canonical parent-relative identities")
    void resolvesResourceIds() {
        assertEquals(List.of(
                "file:///project/shared/net.cfg",
                "file:///project/conf/",
                "app.cfg"), SourceMapSnippets.resourceIds());
    }

    @Test
    @DisplayName("limits reports the source-unit limit")
    void reportsUnitLimit() {
        assertEquals(SourceLimit.UNITS, SourceMapSnippets.limits());
    }

    @Test
    @DisplayName("origins describes an included source and its directive")
    void describesIncludedOrigin() {
        assertEquals("included at #0:0..18", SourceMapSnippets.originsExample());
    }

    @Test
    @DisplayName("hygiene normalization returns root and preserved contexts")
    void normalizesHygieneContexts() {
        assertArrayEquals(new int[]{0, 7}, SourceMapSnippets.hygieneExample());
    }

    @Test
    @DisplayName("sweep removes the superseded and rejected roots")
    void sweepsRoots() {
        assertEquals(2, SourceMapSnippets.sweep());
    }
}
