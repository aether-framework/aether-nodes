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

package de.splatgames.aether.nodes.process.toolchain.diagnostic;

import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies presumed-name fallback and generated-source refinement semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LocationMapperTest {

    @Test
    @DisplayName("the shared empty mapper never attributes a location")
    void mapsNothing() {
        final LocationMapper mapper = LocationMapper.none();

        assertThat(mapper).isSameAs(LocationMapper.none());
        assertThat(mapper.map(ToolLocation.of("x", 1, 1, ToolLocation.ColumnKind.UNKNOWN))).isNull();
        assertThatNullPointerException().isThrownBy(() -> mapper.map(null));
    }

    @Test
    @DisplayName("a presumed name maps to the complete guest line without refinement")
    void mapsPresumedNameToWholeLine() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest.tiny", "zero\nhello\nlast"));
        final PresumedNames.Builder names = PresumedNames.builder();
        final String key = names.register(unit);
        final LocationMapper mapper = LocationMapper.of(names.build(), sources, null, null, null);

        assertThat(mapper.map(ToolLocation.of(key, 2, 3, ToolLocation.ColumnKind.UNKNOWN)))
                .isEqualTo(unit.span(5, 10));
        assertThat(mapper.map(ToolLocation.of(key, 99, 1, ToolLocation.ColumnKind.UNKNOWN))).isNull();
        assertThat(mapper.map(ToolLocation.of(key, 0, 0, ToolLocation.ColumnKind.UNKNOWN))).isNull();
    }

    @Test
    @DisplayName("a UTF-8 byte column is converted to a generated UTF-16 column")
    void convertsByteColumnsForRefinement() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest.tiny", "zero\nhello\nlast"));
        final PresumedNames.Builder names = PresumedNames.builder();
        final String key = names.register(unit);
        final String generated = "#line 2 \"" + key + "\"\n\tint é = 1; return M(a) + é\n";
        final AtomicInteger calledLine = new AtomicInteger(-1);
        final AtomicInteger calledColumn = new AtomicInteger(-1);
        final GeneratedSourceMap sourceMap = (line, column) -> {
            calledLine.set(line);
            calledColumn.set(column);
            return unit.span(6, 7);
        };
        final LocationMapper mapper = LocationMapper.of(
                names.build(), sources, "program.c", generated, sourceMap);

        final Span mapped = mapper.map(ToolLocation.of(key, 2, 21, ToolLocation.ColumnKind.BYTE));

        assertThat(mapped).isEqualTo(unit.span(6, 7));
        assertThat(calledLine.get()).isEqualTo(1);
        assertThat(calledColumn.get()).isEqualTo(19);
    }

    @Test
    @DisplayName("display columns on non-ASCII or tabbed text fall back to the whole guest line")
    void rejectsAmbiguousDisplayColumns() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest.tiny", "zero\nhello\nlast"));
        final PresumedNames.Builder names = PresumedNames.builder();
        final String key = names.register(unit);
        final String generated = "#line 2 \"" + key + "\"\n\tint é = 1;\n";
        final LocationMapper mapper = LocationMapper.of(
                names.build(), sources, "program.c", generated, (line, column) -> unit.span(6, 7));

        assertThat(mapper.map(ToolLocation.of(key, 2, 5, ToolLocation.ColumnKind.DISPLAY)))
                .isEqualTo(unit.span(5, 10));
        assertThat(mapper.map(ToolLocation.of(key, 2, 5, ToolLocation.ColumnKind.UNKNOWN)))
                .isEqualTo(unit.span(5, 10));
    }

    @Test
    @DisplayName("uses display conversion only for ASCII generated lines without tabs")
    void handlesAsciiDisplayColumns() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest.tiny", "zero\nhello\nlast"));
        final PresumedNames.Builder names = PresumedNames.builder();
        final String key = names.register(unit);
        final AtomicInteger calls = new AtomicInteger();
        final String generated = "#line 2 \"" + key + "\"\n\tcall();\n#line 3 \"" + key + "\"\nplain();\n";
        final LocationMapper mapper = LocationMapper.of(
                names.build(),
                sources,
                "program.c",
                generated,
                (line, column) -> {
                    calls.incrementAndGet();
                    return unit.span(11, 12);
                });

        assertThat(mapper.map(ToolLocation.of(key, 2, 3, ToolLocation.ColumnKind.DISPLAY)))
                .isEqualTo(unit.span(5, 10));
        assertThat(calls.get()).isZero();
        assertThat(mapper.map(ToolLocation.of(key, 3, 3, ToolLocation.ColumnKind.DISPLAY)))
                .isEqualTo(unit.span(11, 12));
        assertThat(calls.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("repeated generated candidates refine only when they map to one distinct span")
    void handlesRepeatedPresumedPositions() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest.tiny", "zero\nhello\nlast"));
        final PresumedNames.Builder names = PresumedNames.builder();
        final String key = names.register(unit);
        final String generated = "#line 2 \"" + key + "\"\ncall();\n"
                + "#line 2 \"" + key + "\"\ncall();\n";
        final ToolLocation location = ToolLocation.of(key, 2, 2, ToolLocation.ColumnKind.UTF16);
        final LocationMapper same = LocationMapper.of(
                names.build(), sources, "program.c", generated, (line, column) -> unit.span(6, 7));
        final LocationMapper different = LocationMapper.of(
                names.build(),
                sources,
                "program.c",
                generated,
                (line, column) -> line == 1 ? unit.span(6, 7) : unit.span(7, 8));

        assertThat(same.map(location)).isEqualTo(unit.span(6, 7));
        assertThat(different.map(location)).isEqualTo(unit.span(5, 10));
    }

    @Test
    @DisplayName("physical generated-file locations match exact names and path suffixes")
    void mapsGeneratedFileLocations() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest.tiny", "hello"));
        final AtomicInteger calledLine = new AtomicInteger(-1);
        final AtomicInteger calledColumn = new AtomicInteger(-1);
        final LocationMapper mapper = LocationMapper.of(
                PresumedNames.builder().build(),
                sources,
                "program.c",
                "first\nvalue\n",
                (line, column) -> {
                    calledLine.set(line);
                    calledColumn.set(column);
                    return unit.span(1, 2);
                });

        assertThat(mapper.map(ToolLocation.of(
                "/tmp/x/program.c", 2, 2, ToolLocation.ColumnKind.UTF16))).isEqualTo(unit.span(1, 2));
        assertThat(calledLine.get()).isEqualTo(1);
        assertThat(calledColumn.get()).isEqualTo(1);
        assertThat(mapper.map(ToolLocation.of(
                "./program.c", 2, 2, ToolLocation.ColumnKind.UTF16))).isEqualTo(unit.span(1, 2));
        assertThat(mapper.map(ToolLocation.of(
                "xprogram.c", 2, 2, ToolLocation.ColumnKind.UTF16))).isNull();
    }

    @Test
    @DisplayName("an empty generated file name does not match a path separator")
    void rejectsEmptyGeneratedFileName() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest.tiny", "hello"));
        final AtomicInteger calls = new AtomicInteger();
        final LocationMapper mapper = LocationMapper.of(
                PresumedNames.builder().build(),
                sources,
                "",
                "value\n",
                (line, column) -> {
                    calls.incrementAndGet();
                    return unit.span(0, 1);
                });

        assertThat(mapper.map(ToolLocation.of(
                "/", 1, 1, ToolLocation.ColumnKind.UTF16))).isNull();
        assertThat(calls.get()).isZero();
    }

    @Test
    @DisplayName("does not clamp UTF-16 columns before consulting the generated source map")
    void preservesPastEndUtf16Columns() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest.tiny", "hello"));
        final AtomicInteger calledColumn = new AtomicInteger(-1);
        final LocationMapper mapper = LocationMapper.of(
                PresumedNames.builder().build(),
                sources,
                "program.c",
                "short\n",
                (line, column) -> {
                    calledColumn.set(column);
                    return null;
                });

        assertThat(mapper.map(ToolLocation.of(
                "program.c", 1, 100, ToolLocation.ColumnKind.UTF16))).isNull();
        assertThat(calledColumn.get()).isEqualTo(99);
    }

    @Test
    @DisplayName("discards source-map spans from a removed unit or beyond a live unit")
    void discardsStaleMappedSpans() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest.tiny", "hello"));
        final SourceUnit removed = sources.addRoot(SourceText.of("removed.tiny", "x"));
        sources.sweep(root -> root.id().equals(unit.id()));
        final LocationMapper removedMapper = LocationMapper.of(
                PresumedNames.builder().build(),
                sources,
                "program.c",
                "x\n",
                (line, column) -> removed.span(0, 1));
        final LocationMapper pastEndMapper = LocationMapper.of(
                PresumedNames.builder().build(),
                sources,
                "program.c",
                "x\n",
                (line, column) -> new Span(unit.id(), 0, 99));

        assertThat(removedMapper.map(ToolLocation.of(
                "program.c", 1, 1, ToolLocation.ColumnKind.UTF16))).isNull();
        assertThat(pastEndMapper.map(ToolLocation.of(
                "program.c", 1, 1, ToolLocation.ColumnKind.UTF16))).isNull();
    }

    @Test
    @DisplayName("rejects absent required factory arguments")
    void rejectsNullFactoryArguments() {
        final SourceMap sources = SourceMap.create();
        final PresumedNames names = PresumedNames.builder().build();

        assertThatNullPointerException().isThrownBy(() -> LocationMapper.of(null, sources, null, null, null));
        assertThatNullPointerException().isThrownBy(() -> LocationMapper.of(names, null, null, null, null));
    }
}
