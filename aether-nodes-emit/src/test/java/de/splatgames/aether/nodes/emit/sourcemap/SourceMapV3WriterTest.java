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

package de.splatgames.aether.nodes.emit.sourcemap;

import de.splatgames.aether.nodes.emit.CodeWriter;
import de.splatgames.aether.nodes.emit.MappedRegion;
import de.splatgames.aether.nodes.emit.Mapping;
import de.splatgames.aether.nodes.emit.OutputSourceMap;
import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.testkit.Golden;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies Source Map v3 JSON shape, segment deltas, resolution and ordering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SourceMapV3WriterTest {

    /**
     * Nested-region golden JSON.
     */
    private static final String NESTED_JSON = "{\"version\":3,\"file\":\"out.js\","
            + "\"sources\":[\"a.pk\"],\"names\":[\"x\"],\"mappings\":\"AAAA,EAAIA,EAAJ,M\"}";

    @Test
    @DisplayName("nested regions produce verified mapped resume and unmapped segments")
    void writesNestedGolden() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("a.pk", "let x = 1\nlet y = 2\n"));
        final CodeWriter writer = CodeWriter.create();
        try (final MappedRegion _ = writer.mapped(unit.span(0, 9))) {
            writer.write("ab");
            try (final MappedRegion _ = writer.mapped(unit.span(4, 5), "x")) {
                writer.write("cd");
            }
            writer.write("efghij");
        }
        writer.write("k");

        final String json = SourceMapV3Writer.write(
                "out.js", writer.sourceMap(), sources, SourceMapV3Options.defaults());

        assertAll(
                () -> assertThat(writer.toString()).isEqualTo("abcdefghijk"),
                () -> assertThat(writer.sourceMap().mappings()).containsExactly(
                        new Mapping(0, 10, unit.span(0, 9), null, 0),
                        new Mapping(2, 4, unit.span(4, 5), "x", 1)),
                () -> assertThat(json).isEqualTo(NESTED_JSON));
        Golden.assertMatches(Path.of(
                "src/test/resources/de/splatgames/aether/nodes/emit/sourcemap/SourceMapV3WriterTest/nested.json"),
                json);
    }

    @Test
    @DisplayName("multi-line regions emit a continuation at every contained line start")
    void writesMultiLineGolden() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("a.pk", "let x = 1\nlet y = 2\n"));
        final CodeWriter writer = CodeWriter.create().line("{").indent();
        try (final MappedRegion _ = writer.mapped(unit.span(10, 19))) {
            writer.line("x").line("y");
        }
        writer.dedent().line("}");

        final String json = SourceMapV3Writer.write(
                "out.js", writer.sourceMap(), sources, SourceMapV3Options.defaults());

        assertAll(
                () -> assertThat(writer.toString()).isEqualTo("{\n    x\n    y\n}\n"),
                () -> assertThat(json).isEqualTo("{\"version\":3,\"file\":\"out.js\","
                        + "\"sources\":[\"a.pk\"],\"names\":[],\"mappings\":\";IACA;AAAA;A\"}"));
        Golden.assertMatches(Path.of(
                        "src/test/resources/de/splatgames/aether/nodes/emit/sourcemap/"
                                + "SourceMapV3WriterTest/multi-line.json"),
                json);
    }

    @Test
    @DisplayName("line zero column zero emits the canonical AAAA segment")
    void writesLineZeroGolden() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("a.pk", "abc"));
        final CodeWriter writer = CodeWriter.create();
        try (final MappedRegion _ = writer.mapped(unit.span())) {
            writer.write("abc");
        }

        assertThat(SourceMapV3Writer.write(
                "out.js", writer.sourceMap(), sources, SourceMapV3Options.defaults()))
                .isEqualTo("{\"version\":3,\"file\":\"out.js\",\"sources\":[\"a.pk\"],"
                        + "\"names\":[],\"mappings\":\"AAAA\"}");
    }

    @Test
    @DisplayName("source root content and names-disabled fields follow fixed key order")
    void writesOptionalFieldsInOrder() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("a.pk", "let x = 1\nlet y = 2\n"));
        final CodeWriter writer = nestedWriter(unit);
        final SourceMapV3Options options = SourceMapV3Options.defaults()
                .withSourceRoot("../src")
                .withSourcesContent(true)
                .withNames(false);

        final String json = SourceMapV3Writer.write("out.js", writer.sourceMap(), sources, options);

        assertThat(json).isEqualTo("{\"version\":3,\"file\":\"out.js\",\"sourceRoot\":\"../src\","
                + "\"sources\":[\"a.pk\"],\"sourcesContent\":[\"let x = 1\\nlet y = 2\\n\"],"
                + "\"names\":[],\"mappings\":\"AAAA,EAAI,EAAJ,M\"}");
    }

    @Test
    @DisplayName("a segment from an earlier line applies at the start of a later line")
    void findsEarlierLineSegment() {
        final V3Decode.Segment expected = new V3Decode.Segment(0, 0, "a.pk", 0, 0, null);

        assertThat(decodedAt(List.of(expected), 1, 0)).isEqualTo(expected);
    }

    @Test
    @DisplayName("unresolvable used regions become explicit unmapped segments and count once")
    void reportsUnresolvableMappings() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("a.pk", "ab"));
        final CodeWriter writer = CodeWriter.create();
        try (final MappedRegion _ = writer.mapped(unit.span(0, 1))) {
            writer.write("a");
        }
        try (final MappedRegion _ = writer.mapped(new Span(SourceId.of(99), 0, 0))) {
            writer.write("x\ny\nz");
        }
        try (final MappedRegion _ = writer.mapped(unit.span(1, 2))) {
            writer.write("b");
        }

        final SourceMapV3Result result = SourceMapV3Writer.writeWithReport(
                "out.js", writer.sourceMap(), sources,
                SourceMapV3Options.defaults().withResolution(SpanResolution.ORIGINAL));

        assertAll(
                () -> assertThat(result.omittedMappings()).isOne(),
                () -> assertThat(result.json()).contains("\"sources\":[\"a.pk\"]"),
                () -> assertThat(result.json()).contains("\"mappings\":\"AAAA,C;;CAAC\""));
    }

    @Test
    @DisplayName("zero-length mappings produce no segment or omission")
    void ignoresZeroLengthMappings() {
        final SourceMap sources = SourceMap.create();
        final CodeWriter writer = CodeWriter.create();
        try (final MappedRegion _ = writer.mapped(new Span(SourceId.of(99), 0, 0))) {
            // Deliberately empty.
        }
        writer.write("x");

        final SourceMapV3Result result = SourceMapV3Writer.writeWithReport(
                "out.js", writer.sourceMap(), sources,
                SourceMapV3Options.defaults().withResolution(SpanResolution.ORIGINAL));

        assertAll(
                () -> assertThat(result.omittedMappings()).isZero(),
                () -> assertThat(result.json()).isEqualTo("{\"version\":3,\"file\":\"out.js\","
                        + "\"sources\":[],\"names\":[],\"mappings\":\"\"}"));
    }

    @Test
    @DisplayName("explicit generated positions retain equal positions and unmapped entries")
    void writesExplicitPositions() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("a.pk", "a\nb"));
        final List<GeneratedMapping> positions = List.of(
                new GeneratedMapping(0, 0, unit.span(0, 1), "f"),
                new GeneratedMapping(0, 17, null, null),
                new GeneratedMapping(0, 40, unit.span(2, 3), null),
                new GeneratedMapping(0, 40, unit.span(2, 3), null));

        final String json = SourceMapV3Writer.write(
                "out.wasm", positions, sources, SourceMapV3Options.defaults());

        assertThat(json).isEqualTo("{\"version\":3,\"file\":\"out.wasm\",\"sources\":[\"a.pk\"],"
                + "\"names\":[\"f\"],\"mappings\":\"AAAAA,iB,uBACA,AAAA\"}");
    }

    @Test
    @DisplayName("expanded spans resolve to display provenance or their original expansion coordinates")
    void resolvesExpandedSpansBySelectedProvenance() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("call.pk", "macro(arg)"));
        final SourceUnit expansion = sources.beginExpansion(root.span(0, 5), "MACRO", ExpansionKind.FUNCTION_MACRO)
                .unitName("expanded.pk")
                .appendCopied(root.span(6, 9), SegmentRole.ARGUMENT)
                .finish();
        final CodeWriter writer = CodeWriter.create();
        try (final MappedRegion _ = writer.mapped(expansion.span())) {
            writer.write("out");
        }

        final String display = SourceMapV3Writer.write(
                "out.js", writer.sourceMap(), sources, SourceMapV3Options.defaults());
        final String original = SourceMapV3Writer.write(
                "out.js", writer.sourceMap(), sources,
                SourceMapV3Options.defaults().withResolution(SpanResolution.ORIGINAL));

        assertAll(
                () -> assertThat(display).isEqualTo("{\"version\":3,\"file\":\"out.js\","
                        + "\"sources\":[\"call.pk\"],\"names\":[],\"mappings\":\"AAAM\"}"),
                () -> assertThat(original).isEqualTo("{\"version\":3,\"file\":\"out.js\","
                        + "\"sources\":[\"expanded.pk\"],\"names\":[],\"mappings\":\"AAAA\"}"));
    }

    @Test
    @DisplayName("an outer name hidden at its start by an inner mapping is absent from the names table")
    void omitsNameWhoseGeneratedStartHasNoFlattenedRun() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("a.pk", "abcdef"));
        final CodeWriter writer = CodeWriter.create();
        try (final MappedRegion _ = writer.mapped(unit.span(0, 4), "outer")) {
            try (final MappedRegion _ = writer.mapped(unit.span(4, 6), "inner")) {
                writer.write("ab");
            }
            writer.write("cd");
        }

        assertThat(SourceMapV3Writer.write(
                "out.js", writer.sourceMap(), sources, SourceMapV3Options.defaults()))
                .isEqualTo("{\"version\":3,\"file\":\"out.js\",\"sources\":[\"a.pk\"],"
                        + "\"names\":[\"inner\"],\"mappings\":\"AAAIA,EAAJ\"}");
    }

    @Test
    @DisplayName("seeded explicit positions survive independent VLQ decoding")
    void roundTripsSeededPositions() {
        final Random random = new Random(0x454D_3103L);
        for (int trial = 0; trial < 500; trial++) {
            final SourceMap sources = SourceMap.create();
            final ArrayList<SourceUnit> units = new ArrayList<>();
            final int unitCount = 1 + random.nextInt(3);
            for (int unit = 0; unit < unitCount; unit++) {
                units.add(sources.addRoot(SourceText.of(
                        "unit-" + unit + ".pk", randomSourceText(random))));
            }

            final ArrayList<GeneratedMapping> positions = new ArrayList<>();
            final int count = random.nextInt(201);
            for (int index = 0; index < count; index++) {
                final int line = random.nextInt(51);
                final int column = random.nextInt(1_000_001);
                Span original = null;
                String name = null;
                if (random.nextInt(5) != 0) {
                    final SourceUnit unit = units.get(random.nextInt(units.size()));
                    final int startOffset = random.nextInt(unit.length() + 1);
                    final int endOffset = random.nextInt(startOffset, unit.length() + 1);
                    original = unit.span(startOffset, endOffset);
                    if (random.nextInt(10) < 3) {
                        name = "name-" + random.nextInt(11);
                    }
                }
                positions.add(new GeneratedMapping(line, column, original, name));
            }
            positions.sort(Comparator.comparingInt(GeneratedMapping::line)
                    .thenComparingInt(GeneratedMapping::column));

            final String json = SourceMapV3Writer.write(
                    "out.bin", positions, sources, SourceMapV3Options.defaults());
            final V3Decode.DecodedMap decoded = V3Decode.decode(json);
            assertThat(decoded.segments()).hasSameSizeAs(positions);
            for (int index = 0; index < positions.size(); index++) {
                assertDecodedPosition(positions.get(index), decoded.segments().get(index), sources);
            }
        }
    }

    @Test
    @DisplayName("seeded writer programs preserve every innermost mapping lookup")
    void roundTripsSeededWriterPrograms() {
        final Random random = new Random(0x454D_3104L);
        for (int trial = 0; trial < 500; trial++) {
            final SourceMap sources = SourceMap.create();
            final ArrayList<SourceUnit> units = new ArrayList<>();
            final int unitCount = 1 + random.nextInt(3);
            for (int unit = 0; unit < unitCount; unit++) {
                units.add(sources.addRoot(SourceText.of(
                        "writer-" + unit + ".pk", randomSourceText(random))));
            }
            final CodeWriter writer = CodeWriter.create();
            final ArrayList<MappedRegion> open = new ArrayList<>();
            final int operations = random.nextInt(41);
            for (int operation = 0; operation < operations; operation++) {
                switch (random.nextInt(6)) {
                    case 0 -> writer.write(randomWriterText(random));
                    case 1 -> writer.newline();
                    case 2 -> {
                        if (writer.indentLevel() < 3) {
                            writer.indent();
                        }
                    }
                    case 3 -> {
                        if (writer.indentLevel() > 0) {
                            writer.dedent();
                        }
                    }
                    case 4 -> {
                        if (open.size() < 5) {
                            final Span span;
                            if (random.nextInt(5) == 0) {
                                span = new Span(SourceId.of(900_000 + trial), 0, 0);
                            } else {
                                final SourceUnit unit = units.get(random.nextInt(units.size()));
                                final int start = random.nextInt(unit.length() + 1);
                                final int end = random.nextInt(start, unit.length() + 1);
                                span = unit.span(start, end);
                            }
                            final String name = random.nextInt(3) == 0 ? "symbol-" + random.nextInt(7) : null;
                            open.add(writer.mapped(span, name));
                        }
                    }
                    default -> {
                        if (!open.isEmpty()) {
                            open.removeLast().close();
                        }
                    }
                }
            }
            while (!open.isEmpty()) {
                open.removeLast().close();
            }

            final OutputSourceMap map = writer.sourceMap();
            final SourceMapV3Result result = SourceMapV3Writer.writeWithReport(
                    "writer.js",
                    map,
                    sources,
                    SourceMapV3Options.defaults().withResolution(SpanResolution.ORIGINAL));
            final V3Decode.DecodedMap decoded = V3Decode.decode(result.json());
            assertWriterLookups(trial, map, decoded, sources, result.omittedMappings());
        }
    }

    @Test
    @DisplayName("explicit positions reject the first decreasing coordinate")
    void rejectsOutOfOrderPositions() {
        final SourceMap sources = SourceMap.create();
        final List<GeneratedMapping> positions = List.of(
                new GeneratedMapping(1, 0, null, null),
                new GeneratedMapping(0, 9, null, null));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> SourceMapV3Writer.write(
                        "out", positions, sources, SourceMapV3Options.defaults()))
                .withMessageContaining("index 1");
    }

    @Test
    @DisplayName("source ids rather than formatted names determine source entries")
    void keepsDistinctUnitsWithEqualNames() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit first = sources.addRoot(SourceText.of("a.pk", "a"));
        final SourceUnit second = sources.addRoot(SourceText.of("a.pk", "b"));
        final List<GeneratedMapping> positions = List.of(
                new GeneratedMapping(0, 0, first.span(), null),
                new GeneratedMapping(0, 1, second.span(), null));

        final String json = SourceMapV3Writer.write(
                "out", positions, sources, SourceMapV3Options.defaults());

        assertThat(json).contains("\"sources\":[\"a.pk\",\"a.pk\"]");
    }

    @Test
    @DisplayName("JSON string quoting handles quotes controls and lone surrogates")
    void quotesJsonStrings() {
        final SourceMap sources = SourceMap.create();
        final String file = new String(new char[]{'a', '"', 'b', '\\', 'c', 1, 0xD800, '.', 'j', 's'});

        final String json = SourceMapV3Writer.write(
                file, List.of(), sources, SourceMapV3Options.defaults());

        assertThat(json).startsWith("{\"version\":3,\"file\":\"a\\\"b\\\\c\\u0001\\ud800.js\"");
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("long generated and original lines export within the linear scaling guard")
    void exportsLongLinesWithinScalingGuard() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("minified.pk", "x".repeat(1_000_000)));
        final CodeWriter writer = CodeWriter.create();
        for (int region = 0; region < 200_000; region++) {
            try (final MappedRegion _ = writer.mapped(unit.span(region * 5, region * 5 + 1))) {
                writer.write("123456789");
            }
            writer.write(" ");
        }

        final OutputSourceMap map = writer.sourceMap();
        final String json = SourceMapV3Writer.write(
                "minified.js",
                map,
                sources,
                SourceMapV3Options.defaults().withResolution(SpanResolution.ORIGINAL));

        assertAll(
                () -> assertThat(map.text()).hasSize(2_000_000),
                () -> assertThat(map.mappings()).hasSize(200_000),
                () -> assertThat(json).contains("\"sources\":[\"minified.pk\"]"));
    }

    @Test
    @DisplayName("all public arguments and list elements reject null")
    void rejectsNulls() {
        final SourceMap sources = SourceMap.create();
        final OutputSourceMap map = OutputSourceMap.empty();
        final SourceMapV3Options options = SourceMapV3Options.defaults();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(
                        () -> SourceMapV3Writer.write(null, map, sources, options)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> SourceMapV3Writer.write("out", (OutputSourceMap) null, sources, options)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> SourceMapV3Writer.write("out", map, null, options)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> SourceMapV3Writer.write("out", map, sources, null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> SourceMapV3Writer.write("out", Collections.singletonList(null), sources, options)));
    }

    /**
     * Builds deterministic text containing every line-ending shape and UTF-16 surrogate pairs.
     *
     * @param random deterministic random source
     * @return random source text
     */
    @NotNull
    private static String randomSourceText(@NotNull final Random random) {
        final StringBuilder text = new StringBuilder();
        final int pieces = random.nextInt(41);
        for (int piece = 0; piece < pieces; piece++) {
            switch (random.nextInt(8)) {
                case 0 -> text.append((char) ('a' + random.nextInt(26)));
                case 1 -> text.append('\n');
                case 2 -> text.append('\r');
                case 3 -> text.append("\r\n");
                case 4 -> text.append("😀");
                case 5 -> text.append('\t');
                case 6 -> text.append('\u0085');
                default -> text.append("xy");
            }
        }
        return text.toString();
    }

    /**
     * Builds a short generated-text fragment with normalized and split line-ending candidates.
     *
     * @param random deterministic random source
     * @return random writer input
     */
    @NotNull
    private static String randomWriterText(@NotNull final Random random) {
        final StringBuilder text = new StringBuilder();
        final int pieces = random.nextInt(6);
        for (int piece = 0; piece < pieces; piece++) {
            switch (random.nextInt(7)) {
                case 0 -> text.append((char) ('a' + random.nextInt(26)));
                case 1 -> text.append('\n');
                case 2 -> text.append('\r');
                case 3 -> text.append("\r\n");
                case 4 -> text.append("😀");
                case 5 -> text.append('\t');
                default -> text.append("xy");
            }
        }
        return text.toString();
    }

    /**
     * Verifies decoded lookup semantics against a brute-force mapping oracle.
     *
     * @param trial seeded trial number used in assertion descriptions
     * @param map generated text and mappings
     * @param decoded independently decoded Source Map v3 object
     * @param sources source lineage owning resolvable spans
     * @param omittedMappings reported distinct omission count
     */
    private static void assertWriterLookups(final int trial, @NotNull final OutputSourceMap map,
                                            @NotNull final V3Decode.DecodedMap decoded,
                                            @NotNull final SourceMap sources, final int omittedMappings) {
        int previousLine = -1;
        int previousColumn = -1;
        final Set<String> usedSources = new LinkedHashSet<>();
        for (final V3Decode.Segment segment : decoded.segments()) {
            if (segment.generatedLine() == previousLine) {
                assertThat(segment.generatedColumn()).as("trial %s generated columns", trial)
                        .isGreaterThan(previousColumn);
            } else {
                assertThat(segment.generatedLine()).as("trial %s generated lines", trial)
                        .isGreaterThan(previousLine);
            }
            previousLine = segment.generatedLine();
            previousColumn = segment.generatedColumn();
            if (segment.source() != null) {
                usedSources.add(segment.source());
            }
        }
        assertThat(decoded.sources()).as("trial %s source table", trial)
                .containsExactlyElementsOf(usedSources);

        final List<Mapping> mappings = map.mappings();
        final boolean[] omitted = new boolean[mappings.size()];
        for (int offset = 0; offset < map.text().length(); offset++) {
            final int mappingIndex = innermostMapping(mappings, offset);
            final long generated = naiveCoordinate(map.text(), offset);
            final V3Decode.Segment actual = decodedAt(
                    decoded.segments(), (int) (generated >>> 32), (int) generated);
            if (mappingIndex < 0) {
                assertThat(actual == null || actual.source() == null)
                        .as("trial %s offset %s is unmapped", trial, offset).isTrue();
                continue;
            }
            final Mapping mapping = mappings.get(mappingIndex);
            final SourceUnit unit = sources.findUnit(mapping.span().unit());
            if (unit == null || mapping.span().start() > unit.length()) {
                omitted[mappingIndex] = true;
                assertThat(actual == null || actual.source() == null)
                        .as("trial %s offset %s is unresolvable", trial, offset).isTrue();
                continue;
            }
            final long original = naiveCoordinate(unit.text().asString(), mapping.span().start());
            assertThat(actual).as("trial %s offset %s mapped segment", trial, offset).isNotNull();
            assertAll(
                    () -> assertThat(actual.source()).isEqualTo(unit.name()),
                    () -> assertThat(actual.originalLine()).isEqualTo((int) (original >>> 32)),
                    () -> assertThat(actual.originalColumn()).isEqualTo((int) original));
        }
        int expectedOmitted = 0;
        for (final boolean failed : omitted) {
            if (failed) {
                expectedOmitted++;
            }
        }
        assertThat(omittedMappings).as("trial %s omitted mappings", trial).isEqualTo(expectedOmitted);
    }

    /**
     * Finds the last decoded segment not after one generated position.
     *
     * <p>Source Map lookup carries the last segment forward across generated line boundaries. A one-field segment still
     * replaces the preceding mapped segment because its source is {@code null}.
     *
     * @param segments ordered decoded segments
     * @param line generated line
     * @param column generated UTF-16 column
     * @return applicable segment, or {@code null} when no preceding segment exists
     */
    @Nullable
    private static V3Decode.Segment decodedAt(@NotNull final List<V3Decode.Segment> segments,
                                              final int line, final int column) {
        V3Decode.Segment found = null;
        for (final V3Decode.Segment segment : segments) {
            if (segment.generatedLine() > line) {
                break;
            }
            if (segment.generatedLine() < line
                    || (segment.generatedLine() == line && segment.generatedColumn() <= column)) {
                found = segment;
            }
        }
        return found;
    }

    /**
     * Finds the innermost non-empty mapping covering one generated offset by exhaustive scan.
     *
     * @param mappings mappings in generated-range order
     * @param offset generated UTF-16 offset
     * @return mapping index, or {@code -1} for unmapped text
     */
    private static int innermostMapping(@NotNull final List<Mapping> mappings, final int offset) {
        int found = -1;
        for (int index = 0; index < mappings.size(); index++) {
            final Mapping mapping = mappings.get(index);
            if (!mapping.isEmpty() && mapping.start() <= offset && offset < mapping.end()) {
                found = index;
            }
        }
        return found;
    }

    /**
     * Compares one decoded segment with its explicit-position input.
     *
     * @param expected explicit generated mapping
     * @param actual independently decoded segment
     * @param sources source lineage owning the original span
     */
    private static void assertDecodedPosition(@NotNull final GeneratedMapping expected,
                                              @NotNull final V3Decode.Segment actual,
                                              @NotNull final SourceMap sources) {
        if (expected.original() == null) {
            assertThat(actual).isEqualTo(new V3Decode.Segment(
                    expected.line(), expected.column(), null, -1, -1, null));
            return;
        }
        final SourceUnit unit = sources.findUnit(expected.original().unit());
        if (unit == null) {
            throw new AssertionError("test source unit disappeared");
        }
        final long coordinate = naiveCoordinate(unit.text().asString(), expected.original().start());
        assertThat(actual).isEqualTo(new V3Decode.Segment(
                expected.line(),
                expected.column(),
                unit.name(),
                (int) (coordinate >>> 32),
                (int) coordinate,
                expected.name()));
    }

    /**
     * Computes a zero-based source coordinate without using the production line map.
     *
     * @param text complete source text
     * @param offset UTF-16 offset from zero through the text length
     * @return line in the high 32 bits and column in the low 32 bits
     */
    private static long naiveCoordinate(@NotNull final String text, final int offset) {
        int line = 0;
        int lineStart = 0;
        int cursor = 0;
        while (cursor < offset) {
            final char character = text.charAt(cursor);
            if (character == '\r') {
                if (cursor + 1 < text.length() && text.charAt(cursor + 1) == '\n') {
                    if (cursor + 1 == offset) {
                        break;
                    }
                    cursor += 2;
                } else {
                    cursor++;
                }
                line++;
                lineStart = cursor;
            } else if (character == '\n') {
                cursor++;
                line++;
                lineStart = cursor;
            } else {
                cursor++;
            }
        }
        return ((long) line << 32) | ((offset - lineStart) & 0xFFFF_FFFFL);
    }

    /**
     * Builds the nested-region golden writer for option variants.
     *
     * @param unit source unit supplying both spans
     * @return a closed-region writer containing {@code abcdefghijk}
     */
    @NotNull
    private static CodeWriter nestedWriter(@NotNull final SourceUnit unit) {
        final CodeWriter writer = CodeWriter.create();
        try (final MappedRegion _ = writer.mapped(unit.span(0, 9))) {
            writer.write("ab");
            try (final MappedRegion _ = writer.mapped(unit.span(4, 5), "x")) {
                writer.write("cd");
            }
            writer.write("efghij");
        }
        return writer.write("k");
    }
}
