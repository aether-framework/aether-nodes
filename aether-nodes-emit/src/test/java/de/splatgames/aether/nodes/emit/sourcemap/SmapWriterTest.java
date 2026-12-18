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

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.SortedMap;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies JSR-45 file tables, line anchoring, run compression and input validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SmapWriterTest {

    @Test
    @DisplayName("multi-line indented region writes the verified SMAP golden")
    void writesMultiLineGolden() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("a.pk", "let x = 1\nlet y = 2\n"));
        final CodeWriter writer = CodeWriter.create().line("{").indent();
        try (final MappedRegion _ = writer.mapped(unit.span(10, 19))) {
            writer.line("x").line("y");
        }
        writer.dedent().line("}");

        final String smap = SmapWriter.write(
                "Out.java", writer.sourceMap(), sources, SmapOptions.defaults());

        assertThat(smap).isEqualTo(
                "SMAP\nOut.java\nGuest\n*S Guest\n*F\n1 a.pk\n*L\n2#1:2,2\n*E\n");
        Golden.assertMatches(Path.of(
                "src/test/resources/de/splatgames/aether/nodes/emit/sourcemap/SmapWriterTest/multi-line.smap"),
                smap);
    }

    @Test
    @DisplayName("explicit lines sort numerically and compress ascending and repeated runs")
    void writesCompressedExplicitLines() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit a = sources.addRoot(SourceText.of("a.pk", "1\n2\n3\n4\n5\n6\n7\n"));
        final SourceUnit b = sources.addRoot(SourceText.of("b.pk", "1\n2\n3\n4\n"));
        final SortedMap<Integer, Span> lines = new TreeMap<>(Comparator.reverseOrder());
        lines.put(2, lineSpan(a, 1));
        lines.put(3, lineSpan(a, 2));
        lines.put(4, lineSpan(a, 3));
        lines.put(5, lineSpan(a, 7));
        lines.put(6, lineSpan(a, 7));
        lines.put(7, lineSpan(a, 7));
        lines.put(9, lineSpan(b, 4));
        final SmapOptions options = SmapOptions.defaults().withPaths(
                unit -> unit.name().equals("a.pk") ? "src/a.pk" : unit.name());

        final String smap = SmapWriter.write("Out.java", lines, sources, options);
        final Map<Integer, JdsolReader.Origin> decoded = JdsolReader.read(smap);

        assertAll(
                () -> assertThat(smap).isEqualTo("""
                        SMAP
                        Out.java
                        Guest
                        *S Guest
                        *F
                        + 1 a.pk
                        src/a.pk
                        2 b.pk
                        *L
                        1#1,3:2
                        7:5,3
                        4#2:9
                        *E
                        """),
                () -> assertThat(decoded).containsEntry(2, new JdsolReader.Origin(1, 1)),
                () -> assertThat(decoded).containsEntry(4, new JdsolReader.Origin(1, 3)),
                () -> assertThat(decoded).containsEntry(5, new JdsolReader.Origin(1, 7)),
                () -> assertThat(decoded).containsEntry(7, new JdsolReader.Origin(1, 7)),
                () -> assertThat(decoded).containsEntry(9, new JdsolReader.Origin(2, 4)));

        Golden.assertMatches(Path.of(
                        "src/test/resources/de/splatgames/aether/nodes/emit/sourcemap/"
                                + "SmapWriterTest/compressed.smap"),
                smap);
    }

    @Test
    @DisplayName("line anchor chooses first non-whitespace mapping before a later inner mapping")
    void anchorsAtFirstNonWhitespace() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("a.pk", "outer\ninner"));
        final CodeWriter writer = CodeWriter.create();
        try (final MappedRegion _ = writer.mapped(unit.span(0, 5))) {
            writer.write("    x = ");
            try (final MappedRegion _ = writer.mapped(unit.span(6, 11))) {
                writer.write("f(y)");
            }
        }

        final String smap = SmapWriter.write(
                "Out.java", writer.sourceMap(), sources, SmapOptions.defaults());

        assertThat(smap).contains("*L\n1#1:1\n*E\n");
    }

    @Test
    @DisplayName("whitespace-only line falls back to its first non-empty mapping")
    void fallsBackToFirstMappingStart() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("a.pk", "source"));
        final CodeWriter writer = CodeWriter.create();
        try (final MappedRegion _ = writer.mapped(unit.span())) {
            writer.line("   ");
        }

        final String smap = SmapWriter.write(
                "Out.java", writer.sourceMap(), sources, SmapOptions.defaults());

        assertThat(smap).contains("*L\n1#1:1\n*E\n");
    }

    @Test
    @DisplayName("empty maps still write a complete SMAP envelope")
    void writesEmptyMap() {
        final String smap = SmapWriter.write(
                "Out.java", OutputSourceMap.empty(), SourceMap.create(), SmapOptions.defaults());

        assertThat(smap).isEqualTo("SMAP\nOut.java\nGuest\n*S Guest\n*F\n*L\n*E\n");
    }

    @Test
    @DisplayName("file declarations derive sanitized basename and path forms")
    void writesSanitizedFileForms() {
        final SourceMap pathSources = SourceMap.create();
        final SourceUnit path = pathSources.addRoot(SourceText.of("ignored", "x"));
        final SortedMap<Integer, Span> onePath = new TreeMap<>();
        onePath.put(1, path.span());
        final String pathSmap = SmapWriter.write(
                "Out.java", onePath, pathSources,
                SmapOptions.defaults().withPaths(_ -> "dir/sub/a.pk"));

        final SourceMap newlineSources = SourceMap.create();
        final SourceUnit newline = newlineSources.addRoot(SourceText.of("a\nb", "x"));
        final SortedMap<Integer, Span> oneNewline = new TreeMap<>();
        oneNewline.put(1, newline.span());
        final String newlineSmap = SmapWriter.write(
                "Out.java", oneNewline, newlineSources, SmapOptions.defaults());

        final SourceMap emptySources = SourceMap.create();
        final SourceUnit empty = emptySources.addRoot(SourceText.of("", "x"));
        final SortedMap<Integer, Span> oneEmpty = new TreeMap<>();
        oneEmpty.put(1, empty.span());
        final String emptySmap = SmapWriter.write(
                "Out.java", oneEmpty, emptySources, SmapOptions.defaults());

        final SourceMap directorySources = SourceMap.create();
        final SourceUnit directory = directorySources.addRoot(SourceText.of("dir/", "x"));
        final SortedMap<Integer, Span> oneDirectory = new TreeMap<>();
        oneDirectory.put(1, directory.span());
        final String directorySmap = SmapWriter.write(
                "Out.java", oneDirectory, directorySources, SmapOptions.defaults());

        final SourceMap leadingSources = SourceMap.create();
        final SourceUnit leading = leadingSources.addRoot(SourceText.of(" b.pk", "x"));
        final SortedMap<Integer, Span> oneLeading = new TreeMap<>();
        oneLeading.put(1, leading.span());
        final String leadingSmap = SmapWriter.write(
                "Out.java", oneLeading, leadingSources, SmapOptions.defaults());

        assertAll(
                () -> assertThat(pathSmap).contains("*F\n+ 1 a.pk\ndir/sub/a.pk\n*L"),
                () -> assertThat(newlineSmap).contains("*F\n1 a b\n*L"),
                () -> assertThat(emptySmap).contains("*F\n1 #0\n*L"),
                () -> assertThat(directorySmap).contains("*F\n1 dir/\n*L"),
                () -> assertThat(leadingSmap).contains("*F\n1 _b.pk\n*L"));
    }

    @Test
    @DisplayName("unresolvable selected mappings are omitted and counted once")
    void reportsUnresolvableMappings() {
        final SourceMap sources = SourceMap.create();
        final CodeWriter writer = CodeWriter.create();
        try (final MappedRegion _ = writer.mapped(new Span(SourceId.of(99), 0, 0))) {
            writer.line("x").line("y");
        }

        final SmapResult result = SmapWriter.writeWithReport(
                "Out.java", writer.sourceMap(), sources,
                SmapOptions.defaults().withResolution(SpanResolution.ORIGINAL));

        assertAll(
                () -> assertThat(result.omittedMappings()).isOne(),
                () -> assertThat(result.smap()).isEqualTo(
                        "SMAP\nOut.java\nGuest\n*S Guest\n*F\n*L\n*E\n"));
    }

    @Test
    @DisplayName("seeded explicit line maps survive independent JDI-style decoding")
    void roundTripsSeededLineMaps() {
        final Random random = new Random(0x454D_4501L);
        for (int trial = 0; trial < 300; trial++) {
            final SourceMap sources = SourceMap.create();
            final ArrayList<SourceUnit> units = new ArrayList<>();
            final int unitCount = 1 + random.nextInt(3);
            for (int unit = 0; unit < unitCount; unit++) {
                units.add(sources.addRoot(SourceText.of(
                        "unit-" + unit + ".pk", smapSourceText(unit))));
            }
            final SortedMap<Integer, Span> lines = new TreeMap<>(Comparator.reverseOrder());
            final TreeMap<Integer, Span> ascending = new TreeMap<>();
            int outputLine = 0;
            final int entryCount = random.nextInt(101);
            for (int entry = 0; entry < entryCount; entry++) {
                outputLine += 1 + random.nextInt(3);
                final Span span;
                if (random.nextInt(10) == 0) {
                    span = new Span(SourceId.of(800_000 + trial), 0, 0);
                } else {
                    final SourceUnit unit = units.get(random.nextInt(units.size()));
                    span = lineSpan(unit, 1 + random.nextInt(20));
                }
                lines.put(outputLine, span);
                ascending.put(outputLine, span);
            }

            final SmapResult result = SmapWriter.writeWithReport(
                    "Out.java",
                    lines,
                    sources,
                    SmapOptions.defaults().withResolution(SpanResolution.ORIGINAL));
            final Map<Integer, JdsolReader.Origin> decoded = JdsolReader.read(result.smap());
            final TreeMap<Integer, JdsolReader.Origin> expected = new TreeMap<>();
            final Map<SourceId, Integer> fileIds = new LinkedHashMap<>();
            int omitted = 0;
            for (final Map.Entry<Integer, Span> entry : ascending.entrySet()) {
                final SourceUnit unit = sources.findUnit(entry.getValue().unit());
                if (unit == null) {
                    omitted++;
                    continue;
                }
                final int fileId = fileIds.computeIfAbsent(unit.id(), _ -> fileIds.size() + 1);
                final int inputLine = unit.text().lines().lineOf(entry.getValue().start()) + 1;
                expected.put(entry.getKey(), new JdsolReader.Origin(fileId, inputLine));
            }

            assertThat(decoded).as("trial %s decoded lines", trial)
                    .containsExactlyEntriesOf(expected);
            assertThat(result.omittedMappings()).as("trial %s omissions", trial)
                    .isEqualTo(omitted);
        }
    }

    @Test
    @DisplayName("seeded writer maps choose the same source line as a naive per-line scan")
    void roundTripsSeededWriterMaps() {
        final Random random = new Random(0x454D_4502L);
        for (int trial = 0; trial < 300; trial++) {
            final SourceMap sources = SourceMap.create();
            final ArrayList<SourceUnit> units = new ArrayList<>();
            final int unitCount = 1 + random.nextInt(3);
            for (int unit = 0; unit < unitCount; unit++) {
                units.add(sources.addRoot(SourceText.of("writer-" + unit + ".pk", smapSourceText(unit))));
            }
            final CodeWriter writer = CodeWriter.create();
            final ArrayList<MappedRegion> open = new ArrayList<>();
            final int operations = random.nextInt(81);
            for (int operation = 0; operation < operations; operation++) {
                switch (random.nextInt(7)) {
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
                            final SourceUnit unit = units.get(random.nextInt(units.size()));
                            final int start = random.nextInt(unit.length() + 1);
                            final int end = random.nextInt(start, unit.length() + 1);
                            open.add(writer.mapped(unit.span(start, end)));
                        }
                    }
                    case 5 -> {
                        if (!open.isEmpty()) {
                            open.removeLast().close();
                        }
                    }
                    default -> writer.append(randomWriterText(random));
                }
            }
            while (!open.isEmpty()) {
                open.removeLast().close();
            }

            final OutputSourceMap map = writer.sourceMap();
            final SmapResult result = SmapWriter.writeWithReport(
                    "Out.java", map, sources, SmapOptions.defaults().withResolution(SpanResolution.ORIGINAL));

            assertThat(JdsolReader.read(result.smap())).as("trial %s selected lines", trial)
                    .containsExactlyEntriesOf(naiveLineOrigins(map, sources));
        }
    }

    @Test
    @DisplayName("invalid output names keys nulls and values are rejected")
    void validatesInputs() {
        final SourceMap sources = SourceMap.create();
        final SortedMap<Integer, Span> zero = new TreeMap<>();
        zero.put(0, new Span(SourceId.of(0), 0, 0));
        final SortedMap<Integer, Span> nullKey = new TreeMap<>(Comparator.nullsFirst(Comparator.naturalOrder()));
        nullKey.put(null, new Span(SourceId.of(0), 0, 0));
        final SortedMap<Integer, Span> nullValue = new TreeMap<>();
        nullValue.put(1, null);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SmapWriter.write(
                                "Out\n.java", Collections.emptySortedMap(), sources, SmapOptions.defaults())),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> SmapWriter.write("Out.java", zero, sources, SmapOptions.defaults())),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SmapWriter.write("Out.java", nullKey, sources, SmapOptions.defaults())),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SmapWriter.write("Out.java", nullValue, sources, SmapOptions.defaults())),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SmapWriter.write(
                                "Out.java", (SortedMap<Integer, Span>) null, sources, SmapOptions.defaults())));
    }

    /**
     * Builds twenty source lines with LF, CRLF and lone-CR terminators.
     *
     * @param seed unit-specific character offset
     * @return deterministic mixed-line-ending source text
     */
    @NotNull
    private static String smapSourceText(final int seed) {
        final StringBuilder text = new StringBuilder();
        for (int line = 0; line < 20; line++) {
            text.append((char) ('a' + (seed + line) % 26));
            switch (line % 3) {
                case 0 -> text.append('\n');
                case 1 -> text.append("\r\n");
                default -> text.append('\r');
            }
        }
        return text.toString();
    }

    /**
     * Returns a one-code-unit span at the start of a one-based source line.
     *
     * @param unit the source unit
     * @param line the one-based source line
     * @return a non-empty span beginning at that line
     */
    @NotNull
    private static Span lineSpan(@NotNull final SourceUnit unit, final int line) {
        final int start = unit.text().lines().lineStart(line - 1);
        return unit.span(start, start + 1);
    }

    /**
     * Chooses expected SMAP source origins by directly scanning text and every mapping.
     *
     * @param map the completed generated mapping snapshot
     * @param sources source units referenced by the mappings
     * @return expected one-based generated-line origins in ascending order
     */
    @NotNull
    private static Map<Integer, JdsolReader.Origin> naiveLineOrigins(@NotNull final OutputSourceMap map,
                                                                       @NotNull final SourceMap sources) {
        final TreeMap<Integer, JdsolReader.Origin> expected = new TreeMap<>();
        final LinkedHashMap<SourceId, Integer> fileIds = new LinkedHashMap<>();
        final String text = map.text();
        final List<Integer> starts = naiveLineStarts(text);
        for (int line = 0; line < starts.size(); line++) {
            final int lineStart = starts.get(line);
            final int lineEnd = line + 1 < starts.size() ? starts.get(line + 1) : text.length();
            final int contentEnd = lineEnd > lineStart && text.charAt(lineEnd - 1) == '\n'
                    ? lineEnd - 1
                    : lineEnd;
            final Mapping selected = selectedMapping(map.mappings(), text, lineStart, contentEnd, lineEnd);
            if (selected == null) {
                continue;
            }
            final SourceUnit unit = sources.findUnit(selected.span().unit());
            if (unit == null || selected.span().start() > unit.length()) {
                continue;
            }
            final int fileId = fileIds.computeIfAbsent(unit.id(), _ -> fileIds.size() + 1);
            expected.put(line + 1, new JdsolReader.Origin(
                    fileId, naiveLineOf(unit.text().asString(), selected.span().start()) + 1));
        }
        return expected;
    }

    /**
     * Selects a mapping using the documented first-content and first-start fallback rule.
     *
     * @param mappings generated-range mappings
     * @param text complete generated text
     * @param lineStart inclusive line start
     * @param contentEnd exclusive content end without the terminator
     * @param lineEnd exclusive line end including the terminator
     * @return the selected mapping, or {@code null} when the line has no eligible mapping
     */
    @Nullable
    private static Mapping selectedMapping(@NotNull final List<Mapping> mappings, @NotNull final String text,
                                           final int lineStart, final int contentEnd, final int lineEnd) {
        for (int offset = lineStart; offset < contentEnd; offset++) {
            final char character = text.charAt(offset);
            if (character != ' ' && character != '\t') {
                final Mapping covering = innermostMapping(mappings, offset);
                if (covering != null) {
                    return covering;
                }
                break;
            }
        }
        for (final Mapping mapping : mappings) {
            if (!mapping.isEmpty() && mapping.start() >= lineStart && mapping.start() < lineEnd) {
                return mapping;
            }
        }
        return null;
    }

    /**
     * Finds the deepest non-empty mapping covering one generated offset.
     *
     * @param mappings generated-range mappings
     * @param offset generated UTF-16 offset
     * @return the innermost covering mapping, or {@code null} when text is unmapped
     */
    @Nullable
    private static Mapping innermostMapping(@NotNull final List<Mapping> mappings, final int offset) {
        Mapping selected = null;
        for (final Mapping mapping : mappings) {
            if (!mapping.isEmpty() && mapping.start() <= offset && offset < mapping.end()
                    && (selected == null || mapping.nesting() > selected.nesting())) {
                selected = mapping;
            }
        }
        return selected;
    }

    /**
     * Collects zero-based line starts from LF-normalized generated text.
     *
     * @param text complete generated text
     * @return a non-empty ordered list of line starts
     */
    @NotNull
    private static List<Integer> naiveLineStarts(@NotNull final String text) {
        final ArrayList<Integer> starts = new ArrayList<>();
        starts.add(0);
        for (int index = 0; index < text.length(); index++) {
            if (text.charAt(index) == '\n') {
                starts.add(index + 1);
            }
        }
        return starts;
    }

    /**
     * Counts source lines before one valid source offset without using a line map.
     *
     * @param text source text with any supported line terminators
     * @param offset source offset to locate
     * @return the zero-based source line containing the offset
     */
    private static int naiveLineOf(@NotNull final String text, final int offset) {
        int line = 0;
        for (int index = 0; index < offset; index++) {
            if (text.charAt(index) == '\r') {
                if (index + 1 < text.length() && text.charAt(index + 1) == '\n') {
                    if (index + 1 < offset) {
                        index++;
                        line++;
                    }
                } else {
                    line++;
                }
            } else if (text.charAt(index) == '\n') {
                line++;
            }
        }
        return line;
    }

    /**
     * Generates short text containing ordinary content and every normalized line ending.
     *
     * @param random seeded generator controlling the text
     * @return a short generated-text fragment
     */
    @NotNull
    private static String randomWriterText(@NotNull final Random random) {
        final StringBuilder text = new StringBuilder();
        final int length = random.nextInt(9);
        for (int index = 0; index < length; index++) {
            switch (random.nextInt(7)) {
                case 0 -> text.append((char) ('a' + random.nextInt(26)));
                case 1 -> text.append(' ');
                case 2 -> text.append('\t');
                case 3 -> text.append('\n');
                case 4 -> text.append('\r');
                case 5 -> text.append("\r\n");
                default -> text.append("😀");
            }
        }
        return text.toString();
    }
}
