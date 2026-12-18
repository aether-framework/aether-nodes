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

package de.splatgames.aether.nodes.preprocess.text.internal;

import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies output-piece provenance, slicing, and synthesized-anchor selection.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class OutputSinksTest {

    @Test
    @DisplayName("equal-length different synthesized text uses an empty fallback anchor")
    void choosesSafeSynthesizedAnchor() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.cfg", "wxyz-more"));
        final Span site = root.span(0, 4);

        assertAll(
                () -> assertThat(OutputSinks.anchorFor(sources, site, "wxyz")).isSameAs(site),
                () -> assertThat(OutputSinks.anchorFor(sources, site, "abcd"))
                        .isEqualTo(Span.empty(root.id(), 0)),
                () -> assertThat(OutputSinks.anchorFor(sources, site, "longer")).isSameAs(site));
    }

    @Test
    @DisplayName("buffers retain ordered copied and synthesized pieces")
    void accumulatesPieces() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.cfg", "abcdef"));
        final OutputSinks.Buffer buffer = new OutputSinks.Buffer();

        buffer.appendCopied(sources, root.span(1, 3), SegmentRole.ARGUMENT);
        buffer.appendSynthesized("XY", root.span(3, 4));
        buffer.appendCopied(sources, root.span(4, 6), SegmentRole.DEFINITION);

        assertAll(
                () -> assertThat(buffer.text()).isEqualTo("bcXYef"),
                () -> assertThat(buffer.length()).isEqualTo(6),
                () -> assertThat(buffer.lastChar()).isEqualTo('f'),
                () -> assertThat(buffer.pieces()).hasSize(3),
                () -> assertThat(buffer.pieces().get(0).origin()).isEqualTo(root.span(1, 3)),
                () -> assertThat(buffer.pieces().get(1).anchor()).isEqualTo(root.span(3, 4)),
                () -> assertThat(buffer.pieces().get(2).role()).isEqualTo(SegmentRole.DEFINITION));
    }

    @Test
    @DisplayName("slicing adjusts copied origins and retains synthesized anchors")
    void slicesPieces() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.cfg", "abcdef"));
        final OutputSinks.Buffer buffer = new OutputSinks.Buffer();
        buffer.appendCopied(sources, root.span(0, 3), SegmentRole.ARGUMENT);
        buffer.appendSynthesized("XYZ", root.span(3, 4));
        buffer.appendCopied(sources, root.span(3, 6), SegmentRole.DEFINITION);

        final OutputSinks.Buffer slice = buffer.slice(1, 8);

        assertAll(
                () -> assertThat(slice.text()).isEqualTo("bcXYZde"),
                () -> assertThat(slice.pieces()).hasSize(3),
                () -> assertThat(slice.pieces().get(0).origin()).isEqualTo(root.span(1, 3)),
                () -> assertThat(slice.pieces().get(1).anchor()).isEqualTo(root.span(3, 4)),
                () -> assertThat(slice.pieces().get(2).origin()).isEqualTo(root.span(3, 5)));
    }

    @Test
    @DisplayName("copied pieces reject synthesized provenance")
    void rejectsSynthesizedCopyRole() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.cfg", "x"));
        final OutputSinks.Buffer buffer = new OutputSinks.Buffer();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> buffer.appendCopied(sources, root.span(), SegmentRole.SYNTHESIZED));
    }
}
