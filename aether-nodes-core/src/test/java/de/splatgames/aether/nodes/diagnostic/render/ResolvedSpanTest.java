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

package de.splatgames.aether.nodes.diagnostic.render;

import de.splatgames.aether.nodes.source.Span;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies resolved-span filtering, structural equality, hashing and bounded summaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ResolvedSpanTest {

    @Test
    @DisplayName("frame accessors retain order cache results and reuse homogeneous lists")
    void filtersFramesOnce() {
        final Span original = Span.of(2, 1, 2);
        final OriginFrame expansion = new OriginFrame(
                OriginKind.EXPANDED, Span.of(1, 2, 3), null, "M", true);
        final OriginFrame included = new OriginFrame(
                OriginKind.INCLUDED, Span.of(0, 4, 5), null, "inc", false);
        final ResolvedSpan mixed = new ResolvedSpan(
                original, Span.of(0, 8, 9), List.of(expansion, included), false);
        final ResolvedSpan homogeneous = new ResolvedSpan(
                original, Span.of(1, 2, 3), List.of(expansion), false);

        assertAll(
                () -> assertThat(mixed.expansionFrames()).containsExactly(expansion),
                () -> assertThat(mixed.includeFrames()).containsExactly(included),
                () -> assertThat(mixed.expansionFrames()).isSameAs(mixed.expansionFrames()),
                () -> assertThat(mixed.includeFrames()).isSameAs(mixed.includeFrames()),
                () -> assertThat(homogeneous.expansionFrames()).isSameAs(homogeneous.frames()),
                () -> assertThat(homogeneous.includeFrames()).isEmpty());
    }

    @Test
    @DisplayName("relocation and structural equality include display frames and truncation")
    void comparesEveryRetainedPart() {
        final Span original = Span.of(3, 1, 2);
        final Span display = Span.of(0, 7, 8);
        final OriginFrame frame = new OriginFrame(
                OriginKind.SYNTHETIC, display, null, "generated", false);
        final ResolvedSpan first = new ResolvedSpan(original, display, List.of(frame), false);
        final ResolvedSpan equal = new ResolvedSpan(original, display, List.of(frame), false);

        assertAll(
                () -> assertThat(first.relocated()).isTrue(),
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(first).isNotEqualTo(new ResolvedSpan(original, original, List.of(frame), false)),
                () -> assertThat(first).isNotEqualTo(new ResolvedSpan(original, display, List.of(), false)),
                () -> assertThat(first).isNotEqualTo(new ResolvedSpan(original, display, List.of(frame), true)),
                () -> assertThat(first).isNotEqualTo(null));
    }

    @Test
    @DisplayName("resolved spans differing in display and frame site retain distinct hashes")
    void hashesDistinctChainsApart() {
        final Span original = Span.of(9, 0, 0);
        final Set<Integer> hashes = new HashSet<>();
        for (int index = 0; index < 512; index++) {
            final Span display = Span.of(0, index, index + 1);
            final OriginFrame frame = new OriginFrame(
                    OriginKind.INCLUDED, display, null, "same", false);
            hashes.add(new ResolvedSpan(original, display, List.of(frame), false).hashCode());
        }

        assertThat(hashes).hasSize(512);
    }

    @Test
    @DisplayName("debug strings show only locations frame count and truncation")
    void returnsBoundedSummaries() {
        final Span original = Span.of(2, 1, 2);
        final Span display = Span.of(0, 8, 9);

        assertAll(
                () -> assertThat(new ResolvedSpan(original, display, List.of(), false).toString())
                        .isEqualTo("#2:1..2 -> #0:8..9 (0 frames)"),
                () -> assertThat(new ResolvedSpan(original, original, List.of(), false).toString())
                        .isEqualTo("#2:1..2 -> #2:1..2 (0 frames)"),
                () -> assertThat(new ResolvedSpan(original, null, List.of(), true).toString())
                        .isEqualTo("#2:1..2 -> none (0 frames, truncated)"));
    }
}
