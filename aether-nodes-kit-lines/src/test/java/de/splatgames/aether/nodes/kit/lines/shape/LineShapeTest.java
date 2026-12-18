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

package de.splatgames.aether.nodes.kit.lines.shape;

import de.splatgames.aether.nodes.source.text.TextRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies line-shape component contracts and distribution-preserving hashes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LineShapeTest {

    @Test
    @DisplayName("required shape ranges reject null with their component name")
    void rejectsNullRequiredRanges() {
        final TextRange empty = TextRange.of(0, 0);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LineShape.Comment(null, empty))
                        .withMessage("marker"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LineShape.Comment(empty, null))
                        .withMessage("body"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LineShape.Section(null, empty, null, true, null))
                        .withMessage("whole"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LineShape.Section(empty, null, null, true, null))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LineShape.Entry(null, null, null, null))
                        .withMessage("key"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LineShape.Unrecognized(null))
                        .withMessage("content"));
    }

    @Test
    @DisplayName("entry delimiter and value are either both present or both absent")
    void validatesEntryDelimiterAndValuePair() {
        final TextRange range = TextRange.of(0, 1);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new LineShape.Entry(range, range, null, null))
                        .withMessage("a bare key has neither delimiter nor value"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new LineShape.Entry(range, null, range, null))
                        .withMessage("a bare key has neither delimiter nor value"),
                () -> assertThat(new LineShape.Entry(range, null, null, null).delimiter()).isNull(),
                () -> assertThat(new LineShape.Entry(range, range, range, null).value()).isEqualTo(range));
    }

    @Test
    @DisplayName("shape records compare components and retain deterministic literal hashes")
    void comparesAndHashesComponents() {
        final LineShape.Comment comment = new LineShape.Comment(TextRange.of(2, 3), TextRange.of(4, 6));
        final LineShape.Section section = new LineShape.Section(
                TextRange.of(0, 10), TextRange.of(1, 2), TextRange.of(4, 8), true, null);
        final LineShape.Entry entry = new LineShape.Entry(
                TextRange.of(0, 3), TextRange.of(4, 5), TextRange.of(6, 9), null);

        assertAll(
                () -> assertThat(comment).isEqualTo(
                        new LineShape.Comment(TextRange.of(2, 3), TextRange.of(4, 6))),
                () -> assertThat(comment.hashCode()).isEqualTo(806_443_216),
                () -> assertThat(section).isEqualTo(new LineShape.Section(
                        TextRange.of(0, 10), TextRange.of(1, 2), TextRange.of(4, 8), true, null)),
                () -> assertThat(section.hashCode()).isEqualTo(-215_888_048),
                () -> assertThat(entry).isEqualTo(new LineShape.Entry(
                        TextRange.of(0, 3), TextRange.of(4, 5), TextRange.of(6, 9), null)),
                () -> assertThat(entry.hashCode()).isEqualTo(1_809_225_361),
                () -> assertThat(entry).isNotEqualTo(new LineShape.Entry(
                        TextRange.of(0, 3), TextRange.of(4, 5), TextRange.of(6, 8), null)),
                () -> assertThat(new LineShape.Blank()).isEqualTo(new LineShape.Blank()));
    }

    @Test
    @DisplayName("comment section and entry hashes distinguish dense range grids")
    void distributesRangeGridHashes() {
        final Set<Integer> commentHashes = new HashSet<>();
        final Set<Integer> sectionHashes = new HashSet<>();
        final Set<Integer> entryHashes = new HashSet<>();
        for (int index = 0; index < 40_000; index++) {
            final int first = index % 200;
            final int second = index / 200;
            final TextRange one = TextRange.of(0, first);
            final TextRange two = TextRange.of(second, second + 1);
            commentHashes.add(new LineShape.Comment(one, two).hashCode());
            sectionHashes.add(new LineShape.Section(one, two, null, true, null).hashCode());
            entryHashes.add(new LineShape.Entry(one, null, null, two).hashCode());
        }

        assertAll(
                () -> assertThat(commentHashes).hasSizeGreaterThanOrEqualTo(39_000),
                () -> assertThat(sectionHashes).hasSizeGreaterThanOrEqualTo(39_000),
                () -> assertThat(entryHashes).hasSizeGreaterThanOrEqualTo(39_000));
    }
}
