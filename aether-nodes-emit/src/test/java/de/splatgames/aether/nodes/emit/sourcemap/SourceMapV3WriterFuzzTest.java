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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.emit.CodeWriter;
import de.splatgames.aether.nodes.emit.MappedRegion;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.ArrayList;

/**
 * Fuzzes source-map export with nested regions, arbitrary UTF-16 text and both resolution modes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SourceMapV3WriterFuzzTest {

    @FuzzTest
    @DisplayName("random generated maps always export as decodable Source Map v3 JSON")
    void exportNeverThrows(@NotNull final FuzzedDataProvider data) {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("root.pk", data.consumeString(64)));
        final SourceUnit synthetic = sources.addSynthetic(
                SourceText.of("generated.pk", data.consumeString(64)), "generated", null);
        final CodeWriter writer = CodeWriter.create();
        final ArrayList<MappedRegion> open = new ArrayList<>();
        final int operations = data.consumeInt(0, 64);
        for (int operation = 0; operation < operations; operation++) {
            switch (data.consumeInt(0, 3)) {
                case 0 -> writer.write(data.consumeString(16));
                case 1 -> writer.newline();
                case 2 -> {
                    final SourceUnit unit = data.consumeBoolean() ? root : synthetic;
                    final int start = data.consumeInt(0, unit.length());
                    final int end = data.consumeInt(start, unit.length());
                    final Span span = unit.span(start, end);
                    open.add(writer.mapped(span, data.consumeBoolean() ? data.consumeString(8) : null));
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
        final SpanResolution resolution = data.consumeBoolean()
                ? SpanResolution.ORIGINAL
                : SpanResolution.DISPLAY;
        final SourceMapV3Result result = SourceMapV3Writer.writeWithReport(
                "out.js",
                writer.sourceMap(),
                sources,
                SourceMapV3Options.defaults().withResolution(resolution));
        final V3Decode.DecodedMap decoded = V3Decode.decode(result.json());
        int previousLine = -1;
        int previousColumn = -1;
        for (final V3Decode.Segment segment : decoded.segments()) {
            if (segment.generatedLine() < previousLine
                    || (segment.generatedLine() == previousLine && segment.generatedColumn() <= previousColumn)) {
                throw new AssertionError("decoded generated positions are not strictly increasing");
            }
            previousColumn = segment.generatedColumn();
            previousLine = segment.generatedLine();
        }
    }
}
