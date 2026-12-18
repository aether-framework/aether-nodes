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

package de.splatgames.aether.nodes.examples.snippets.emit;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.emit.CodeWriter;
import de.splatgames.aether.nodes.emit.EmitAnnotation;
import de.splatgames.aether.nodes.emit.MappedRegion;
import de.splatgames.aether.nodes.emit.OutputSourceMap;
import de.splatgames.aether.nodes.emit.sourcemap.Base64Vlq;
import de.splatgames.aether.nodes.emit.sourcemap.GeneratedMapping;
import de.splatgames.aether.nodes.emit.sourcemap.SmapOptions;
import de.splatgames.aether.nodes.emit.sourcemap.SmapWriter;
import de.splatgames.aether.nodes.emit.sourcemap.SourceMapV3Options;
import de.splatgames.aether.nodes.emit.sourcemap.SourceMapV3Result;
import de.splatgames.aether.nodes.emit.sourcemap.SourceMapV3Writer;
import de.splatgames.aether.nodes.format.Doc;
import de.splatgames.aether.nodes.format.DocPrinter;
import de.splatgames.aether.nodes.format.Docs;
import de.splatgames.aether.nodes.format.PrintOptions;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

import java.util.List;

/**
 * Supplies complete emission examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class EmitSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private EmitSnippets() {
    }

    /**
     * Writes indented generated text with source regions and exports its Source Map v3 JSON.
     *
     * @return the deterministic compact source-map object
     */
    @NotNull
    public static String writeWithRegions() {
        // @formatter:off
        // @start region="writeWithRegions"
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("hello.pk", "print 1\nprint 2\n"));
        final CodeWriter out = CodeWriter.create();
        out.line("function main() {").indent();
        try (final MappedRegion _ = out.mapped(unit.span(0, 7), "print")) {
            out.line("console.log(1);");
        }
        try (final MappedRegion _ = out.mapped(unit.span(8, 15), "print")) {
            out.line("console.log(2);");
        }
        out.dedent().line("}");
        return SourceMapV3Writer.write("hello.js", out.sourceMap(), sources, SourceMapV3Options.defaults());
        // @end
        // @formatter:on
    }

    /**
     * Writes the same mapped function as {@link #writeWithRegions()} and returns its generated source text.
     *
     * @return LF-terminated generated JavaScript
     */
    @NotNull
    public static String writeMappedSource() {
        // @formatter:off
        // @start region="writeMappedSource"
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("hello.pk", "print 1\nprint 2\n"));
        final CodeWriter out = CodeWriter.create();
        out.line("function main() {").indent();
        try (final MappedRegion _ = out.mapped(unit.span(0, 7), "print")) {
            out.line("console.log(1);");
        }
        try (final MappedRegion _ = out.mapped(unit.span(8, 15), "print")) {
            out.line("console.log(2);");
        }
        out.dedent().line("}");
        return out.toString();
        // @end
        // @formatter:on
    }

    /**
     * Prints a width-aware document while turning its annotations into source regions.
     *
     * @return the laid-out generated function
     */
    @NotNull
    public static String printDocWithRegions() {
        // @formatter:off
        // @start region="printDocWithRegions"
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("call.pk", "f(alpha, beta)"));
        final Doc arguments = Docs.join(Docs.concat(Docs.text(","), Docs.line()), List.of(
                Docs.annotated(unit.span(2, 7), Docs.text("alpha")),
                Docs.annotated(unit.span(9, 13), Docs.text("beta"))));
        final Doc call = Docs.annotated(new EmitAnnotation(unit.span(0, 14), "f"), Docs.group(
                Docs.text("f("), Docs.indent(Docs.softLine(), arguments), Docs.softLine(), Docs.text(");")));
        final CodeWriter out = CodeWriter.create();
        out.line("function main() {").indent();
        out.print(call, DocPrinter.create(PrintOptions.defaults().withLineWidth(16)));
        out.newline().dedent().line("}");
        return out.toString();
        // @end
        // @formatter:on
    }

    /**
     * Uses generated-to-original and original-to-generated map queries.
     *
     * @return whether both query directions identify the recorded region
     */
    public static boolean outputSourceMapQueries() {
        // @formatter:off
        // @start region="outputSourceMapQueries"
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("answer.pk", "answer = 42"));
        final CodeWriter out = CodeWriter.create();
        try (final MappedRegion _ = out.mapped(unit.span(0, 6), "answer")) {
            out.write("answer");
        }
        final OutputSourceMap map = out.sourceMap();
        return unit.span(0, 6).equals(map.originAt(3))
                && map.generatedFor(unit.span(0, 6)).equals(map.mappings());
        // @end
        // @formatter:on
    }

    /**
     * Exports line mappings suitable for a Java class-file source debug extension.
     *
     * @return a complete LF-terminated SMAP
     */
    @NotNull
    public static String smapForJava() {
        // @formatter:off
        // @start region="smapForJava"
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest.pk", "return 42\n"));
        final CodeWriter out = CodeWriter.create();
        try (final MappedRegion _ = out.mapped(unit.span(0, 9))) {
            out.line("return 42;");
        }
        return SmapWriter.write("Guest.java", out.sourceMap(), sources, SmapOptions.defaults());
        // @end
        // @formatter:on
    }

    /**
     * Exports explicit binary byte positions through the Source Map v3 segment model.
     *
     * @return compact JSON containing mapped and unmapped byte offsets
     */
    @NotNull
    public static String generatedMappingsForBinary() {
        // @formatter:off
        // @start region="generatedMappingsForBinary"
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("module.pk", "a\nb"));
        final List<GeneratedMapping> positions = List.of(
                new GeneratedMapping(0, 0, unit.span(0, 1), "header"),
                new GeneratedMapping(0, 17, null, null),
                new GeneratedMapping(0, 40, unit.span(2, 3), null));
        return SourceMapV3Writer.write("module.wasm", positions, sources, SourceMapV3Options.defaults());
        // @end
        // @formatter:on
    }

    /**
     * Encodes and then decodes one signed Base64 VLQ value.
     *
     * @return {@code -17}
     * @throws IllegalStateException if the encoded value unexpectedly fails to decode completely
     */
    public static int vlqRoundTrip() {
        // @formatter:off
        // @start region="vlqRoundTrip"
        final StringBuilder encoded = new StringBuilder();
        Base64Vlq.encode(-17, encoded);
        final long decoded = Base64Vlq.decode(encoded, 0);
        if (decoded == Base64Vlq.MALFORMED || Base64Vlq.nextIndex(decoded) != encoded.length()) {
            throw new IllegalStateException("encoded value did not round-trip");
        }
        return Base64Vlq.value(decoded);
        // @end
        // @formatter:on
    }

    /**
     * Converts omitted source locations into a locationless warning diagnostic.
     *
     * @return the rendered warning message
     */
    @NotNull
    public static String omittedMappingsWarning() {
        // @formatter:off
        // @start region="omittedMappingsWarning"
        final SourceMap sources = SourceMap.create();
        final CodeWriter out = CodeWriter.create();
        try (final MappedRegion _ = out.mapped(new Span(SourceId.of(99), 0, 1))) {
            out.write("x");
        }
        final SourceMapV3Result result = SourceMapV3Writer.writeWithReport(
                "out.js", out.sourceMap(), sources, SourceMapV3Options.defaults());
        final Diagnostic warning = result.toDiagnostic("out.js");
        return warning == null ? "" : warning.message().toPlainString();
        // @end
        // @formatter:on
    }
}
