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

package de.splatgames.aether.nodes.source;

import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies ordered line remaps, one-based presumed positions and sweep cleanup.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SourceMapPresumedPositionTest {

    /**
     * Physical text whose directive starts on zero-based line two at offset four.
     */
    private static final String TEXT = "a\nb\n#line 100 \"virtual.cfg\"\nc\nd\ne\n";

    @Test
    @DisplayName("the line after a directive receives its presented line and physical columns stay unchanged")
    void appliesLineDirectiveSemantics() {
        final SourceMap map = SourceMap.create();
        final SourceUnit unit = map.addRoot(SourceText.of("physical.cfg", TEXT));
        map.setLineRemaps(unit.id(), List.of(new LineRemap(4, 100, "virtual.cfg")));

        assertAll(
                () -> assertThat(map.presumedPosition(unit.id(), 28, ColumnUnit.UTF16))
                        .isEqualTo(new PresumedPosition("virtual.cfg", 100, 1)),
                () -> assertThat(map.presumedPosition(unit.id(), 30, ColumnUnit.UTF16))
                        .isEqualTo(new PresumedPosition("virtual.cfg", 101, 1)),
                () -> assertThat(map.presumedPosition(unit.id(), 32, ColumnUnit.UTF16))
                        .isEqualTo(new PresumedPosition("virtual.cfg", 102, 1)),
                () -> assertThat(map.presumedPosition(unit.id(), 5, ColumnUnit.UTF16))
                        .isEqualTo(new PresumedPosition("virtual.cfg", 99, 2)),
                () -> assertThat(map.fileLocation(unit.span(32, 33))).isEqualTo(unit.span(32, 33)));
    }

    @Test
    @DisplayName("presumed positions materialize virtual text before locating its physical line")
    void materializesVirtualText() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("physical.cfg", "a\nb"));
        final SourceUnit virtual = map.beginExpansion(root.span(), "COPY", ExpansionKind.OTHER)
                .layout(ExpansionLayout.VIRTUAL)
                .appendCopied(root.span(), SegmentRole.ARGUMENT)
                .finish();

        assertThat(virtual.isMaterialized()).isFalse();
        assertAll(
                () -> assertThat(map.presumedPosition(virtual.id(), 2, ColumnUnit.UTF16))
                        .isEqualTo(new PresumedPosition("<COPY expansion>", 2, 1)),
                () -> assertThat(virtual.isMaterialized()).isTrue());
    }

    @Test
    @DisplayName("a computed presented line below one clamps to one")
    void clampsPresentedLineToOne() {
        final SourceMap map = SourceMap.create();
        final SourceUnit unit = map.addRoot(SourceText.of("physical.cfg", TEXT));
        map.setLineRemaps(unit.id(), List.of(new LineRemap(4, 1, "virtual.cfg")));

        assertThat(map.presumedPosition(unit.id(), 4, ColumnUnit.UTF16))
                .isEqualTo(new PresumedPosition("virtual.cfg", 1, 1));
    }

    @Test
    @DisplayName("null names keep the unit name and the last remap at or before the offset wins")
    void selectsLastApplicableRemap() {
        final SourceMap map = SourceMap.create();
        final SourceUnit unit = map.addRoot(SourceText.of("physical.cfg", TEXT));
        map.setLineRemaps(unit.id(), List.of(
                new LineRemap(4, 100, null),
                new LineRemap(30, 7, "second.cfg")));

        assertAll(
                () -> assertThat(map.presumedPosition(unit.id(), 0, ColumnUnit.UTF16))
                        .isEqualTo(new PresumedPosition("physical.cfg", 1, 1)),
                () -> assertThat(map.presumedPosition(unit.id(), 28, ColumnUnit.UTF16))
                        .isEqualTo(new PresumedPosition("physical.cfg", 100, 1)),
                () -> assertThat(map.presumedPosition(unit.id(), 32, ColumnUnit.UTF16))
                        .isEqualTo(new PresumedPosition("second.cfg", 7, 1)));
    }

    @Test
    @DisplayName("remap tables are defensive immutable replacements and an empty table clears them")
    void copiesReplacesAndClearsTables() {
        final SourceMap map = SourceMap.create();
        final SourceUnit unit = map.addRoot(SourceText.of("physical.cfg", TEXT));
        final ArrayList<LineRemap> input = new ArrayList<>();
        input.add(new LineRemap(4, 100, "first.cfg"));
        map.setLineRemaps(unit.id(), input);
        input.set(0, new LineRemap(4, 200, "mutated.cfg"));

        assertAll(
                () -> assertThat(map.lineRemaps(unit.id()))
                        .containsExactly(new LineRemap(4, 100, "first.cfg")),
                () -> assertThatThrownBy(() -> map.lineRemaps(unit.id()).add(new LineRemap(30, 1, null)))
                        .isInstanceOf(UnsupportedOperationException.class));

        map.setLineRemaps(unit.id(), List.of(new LineRemap(30, 7, "second.cfg")));
        assertThat(map.lineRemaps(unit.id())).containsExactly(new LineRemap(30, 7, "second.cfg"));

        map.setLineRemaps(unit.id(), List.of());
        assertThat(map.lineRemaps(unit.id())).isEmpty();
    }

    @Test
    @DisplayName("duplicate unsorted excessive and null remap entries are rejected")
    void validatesRemapTables() {
        final SourceMap map = SourceMap.create();
        final SourceUnit unit = map.addRoot(SourceText.of("physical.cfg", TEXT));
        final ArrayList<LineRemap> withNull = new ArrayList<>();
        withNull.add(null);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> map.setLineRemaps(unit.id(), List.of(
                                new LineRemap(30, 1, null), new LineRemap(4, 2, null))))
                        .withMessageContaining("strictly increasing"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> map.setLineRemaps(unit.id(), List.of(
                                new LineRemap(4, 1, null), new LineRemap(4, 2, null))))
                        .withMessageContaining("strictly increasing"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> map.setLineRemaps(unit.id(), List.of(
                                new LineRemap(TEXT.length() + 1, 1, null))))
                        .withMessageContaining("exceeds source unit length"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> map.setLineRemaps(unit.id(), withNull))
                        .withMessage("remaps[0]"));
    }

    @Test
    @DisplayName("setting remaps from a sweep predicate is rejected without publishing a table")
    void rejectsRemapChangesFromSweepPredicate() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("physical.cfg", TEXT));

        assertThatIllegalStateException()
                .isThrownBy(() -> map.sweep((final SourceUnit unit) -> {
                    map.setLineRemaps(unit.id(), List.of(new LineRemap(4, 100, "virtual.cfg")));
                    return true;
                }))
                .withMessage("source map is being swept");
        assertThat(map.lineRemaps(root.id())).isEmpty();
    }

    @Test
    @DisplayName("sweeping a unit removes its remap table permanently")
    void removesTablesDuringSweep() {
        final SourceMap map = SourceMap.create();
        final ResourceId resource = ResourceId.virtual("root");
        final SourceUnit removed = map.addRoot(SourceText.of("physical.cfg", TEXT), resource);
        map.setLineRemaps(removed.id(), List.of(new LineRemap(4, 100, null)));
        map.addRoot(SourceText.of("physical.cfg", "new"), resource);

        map.sweep((final SourceUnit ignored) -> true);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> map.lineRemaps(removed.id()))
                .withMessageContaining("removed source unit");
    }
}
