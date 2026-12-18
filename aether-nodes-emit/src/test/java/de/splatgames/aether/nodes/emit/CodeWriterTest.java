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

package de.splatgames.aether.nodes.emit;

import de.splatgames.aether.nodes.source.Span;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies generated text normalization, indentation and mapped-region lifecycle.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CodeWriterTest {

    @Test
    @DisplayName("indentation is lazy and blank lines remain empty")
    void indentsOnlyContentLines() {
        final CodeWriter first = CodeWriter.create().indent().write("a\nb");
        final CodeWriter blank = CodeWriter.create().indent().write("a\n\nb");

        assertAll(
                () -> assertThat(first.toString()).isEqualTo("    a\n    b"),
                () -> assertThat(first.position()).isEqualTo(new OutputPosition(11, 1, 5)),
                () -> assertThat(blank.toString()).isEqualTo("    a\n\n    b"),
                () -> assertThat(blank.position()).isEqualTo(new OutputPosition(12, 2, 5)));
    }

    @Test
    @DisplayName("LF CRLF and lone CR normalize to the configured separator")
    void normalizesLineEndings() {
        final CodeWriter lf = CodeWriter.create().write("a\r\nb\rc");
        final CodeWriter crlf = CodeWriter.create(
                CodeWriterOptions.defaults().withLineSeparator("\r\n")).write("a\nb");

        assertAll(
                () -> assertThat(lf.toString()).isEqualTo("a\nb\nc"),
                () -> assertThat(lf.position()).isEqualTo(new OutputPosition(5, 2, 1)),
                () -> assertThat(crlf.toString()).isEqualTo("a\r\nb"),
                () -> assertThat(crlf.position()).isEqualTo(new OutputPosition(4, 1, 1)));
    }

    @Test
    @DisplayName("a CRLF pair remains one break when split across calls")
    void joinsSplitCrLf() {
        final CodeWriter writes = CodeWriter.create().write("a\r").write("\nb");
        final CodeWriter appends = CodeWriter.create().append('a').append('\r').append('\n').append('b');
        final CodeWriter explicit = CodeWriter.create().write("a\r").newline();
        final CodeWriter interveningIndent = CodeWriter.create().write("\r").indent().write("\nx");

        assertAll(
                () -> assertThat(writes.toString()).isEqualTo("a\nb"),
                () -> assertThat(appends.toString()).isEqualTo("a\nb"),
                () -> assertThat(explicit.toString()).isEqualTo("a\n\n"),
                () -> assertThat(interveningIndent.toString()).isEqualTo("\n    x"));
    }

    @Test
    @DisplayName("U+2028 and U+2029 remain ordinary writer content despite JavaScript source-map rules")
    void retainsOrdinaryUnicodeContent() {
        final CodeWriter writer = CodeWriter.create().write("😀  \u0085");

        assertAll(
                () -> assertThat(writer.length()).isEqualTo(5),
                () -> assertThat(writer.position()).isEqualTo(new OutputPosition(5, 0, 5)),
                () -> assertThat(writer.toString()).isEqualTo("😀  \u0085"));
    }

    @Test
    @DisplayName("pending mapped starts resolve after indentation or before a separator")
    void resolvesPendingRegionStarts() {
        final Span span = Span.of(0, 0, 1);
        final CodeWriter content = CodeWriter.create().indent();
        try (final MappedRegion _ = content.mapped(span)) {
            content.write("x");
        }
        final CodeWriter blank = CodeWriter.create();
        try (final MappedRegion _ = blank.mapped(span)) {
            blank.newline();
        }
        final CodeWriter empty = CodeWriter.create();
        try (final MappedRegion _ = empty.mapped(span)) {
            empty.indent();
        }

        assertAll(
                () -> assertThat(content.sourceMap().mappings())
                        .containsExactly(new Mapping(4, 5, span, null, 0)),
                () -> assertThat(blank.sourceMap().mappings())
                        .containsExactly(new Mapping(0, 1, span, null, 0)),
                () -> assertThat(empty.sourceMap().mappings())
                        .containsExactly(new Mapping(0, 0, span, null, 0)));
    }

    @Test
    @DisplayName("an empty nested region at a line start remains within its indented parent")
    void keepsEmptyNestedRegionsAtTheirParentCodeStart() {
        final Span outerSpan = Span.of(0, 0, 9);
        final Span innerSpan = Span.of(0, 4, 5);
        final CodeWriter writer = CodeWriter.create().indent();
        final MappedRegion outer = writer.mapped(outerSpan);
        final MappedRegion inner = writer.mapped(innerSpan);
        inner.close();
        writer.write("abc");
        outer.close();

        assertThat(writer.sourceMap().mappings()).containsExactly(
                new Mapping(4, 7, outerSpan, null, 0),
                new Mapping(4, 4, innerSpan, null, 1));
    }

    @Test
    @DisplayName("region ends include separators written before close")
    void includesSeparatorAtRegionEnd() {
        final Span span = Span.of(0, 0, 1);
        final CodeWriter writer = CodeWriter.create();
        try (final MappedRegion _ = writer.mapped(span, "name")) {
            writer.line("x");
        }

        assertAll(
                () -> assertThat(writer.toString()).isEqualTo("x\n"),
                () -> assertThat(writer.sourceMap().mappings())
                        .containsExactly(new Mapping(0, 2, span, "name", 0)));
    }

    @Test
    @DisplayName("mapped regions enforce LIFO close and become idempotent after success")
    void enforcesRegionLifecycle() {
        final CodeWriter writer = CodeWriter.create();
        final MappedRegion outer = writer.mapped(Span.of(0, 0, 1));
        final MappedRegion inner = writer.mapped(Span.of(0, 1, 2));

        assertThatIllegalStateException()
                .isThrownBy(outer::close)
                .withMessage("cannot close a mapped region while an inner region is still open");
        inner.close();
        inner.close();
        outer.close();
        outer.close();

        assertThat(writer.openRegions()).isZero();
    }

    @Test
    @DisplayName("source map snapshots require closed regions and remain independent")
    void snapshotsClosedRegions() {
        final Span span = Span.of(0, 0, 1);
        final CodeWriter writer = CodeWriter.create();
        final MappedRegion region = writer.mapped(span);
        writer.write("x");

        assertThatIllegalStateException()
                .isThrownBy(writer::sourceMap)
                .withMessage("cannot build a source map while 1 mapped regions are open");
        region.close();
        final OutputSourceMap first = writer.sourceMap();
        writer.write("y");
        final OutputSourceMap second = writer.sourceMap();

        assertAll(
                () -> assertThat(first.text()).isEqualTo("x"),
                () -> assertThat(second.text()).isEqualTo("xy"),
                () -> assertThat(first.mappings()).containsExactly(new Mapping(0, 1, span, null, 0)));
    }

    @Test
    @DisplayName("snapshot ordering places containing mappings before nested mappings")
    void sortsMappingsStably() {
        final Span outerSpan = Span.of(0, 0, 4);
        final Span innerSpan = Span.of(0, 1, 2);
        final Span emptySpan = Span.of(0, 3, 3);
        final CodeWriter writer = CodeWriter.create();
        try (final MappedRegion _ = writer.mapped(outerSpan)) {
            try (final MappedRegion _ = writer.mapped(innerSpan)) {
                writer.write("x");
            }
            try (final MappedRegion _ = writer.mapped(emptySpan)) {
                // Deliberately empty.
            }
        }

        assertThat(writer.sourceMap().mappings()).containsExactly(
                new Mapping(0, 1, outerSpan, null, 0),
                new Mapping(0, 1, innerSpan, null, 1),
                new Mapping(1, 1, emptySpan, null, 1));
    }

    @Test
    @DisplayName("maximum length checks normalized output atomically")
    void enforcesAtomicLengthLimit() {
        final CodeWriter exact = CodeWriter.create(CodeWriterOptions.defaults().withMaxLength(10));
        exact.write("0123456789");
        assertThatIllegalStateException().isThrownBy(() -> exact.write("x"));

        final CodeWriter indentation = CodeWriter.create(
                CodeWriterOptions.defaults().withLineSeparator("\r\n").withMaxLength(5));
        assertThatIllegalStateException().isThrownBy(() -> indentation.write("ab\ncd"));

        assertAll(
                () -> assertThat(exact.toString()).isEqualTo("0123456789"),
                () -> assertThat(indentation.toString()).isEmpty());
    }

    @Test
    @DisplayName("Appendable null and subsequence contracts delegate to normalized writing")
    void implementsAppendableContract() {
        final CodeWriter writer = CodeWriter.create().append(null).append(null, 1, 3);

        assertThatIndexOutOfBoundsException()
                .isThrownBy(() -> writer.append("abc", 2, 1));
        assertAll(
                () -> assertThat(writer.toString()).isEqualTo("nullul"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> writer.write(null))
                        .withMessage("text"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CodeWriter.create(null))
                        .withMessage("options"));
    }

    @Test
    @DisplayName("indentation underflow and overflow are rejected at their exact limits")
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    void enforcesIndentationLimit() {
        final CodeWriter writer = CodeWriter.create();
        assertThatIllegalStateException().isThrownBy(writer::dedent)
                .withMessage("cannot dedent below indentation level 0");
        for (int level = 0; level < CodeWriter.MAX_INDENT_LEVEL; level++) {
            writer.indent();
        }

        assertAll(
                () -> assertThat(writer.indentLevel()).isEqualTo(65_535),
                () -> assertThatIllegalStateException().isThrownBy(writer::indent));
    }

    @Test
    @DisplayName("open-region limit accepts 65535 nested regions and rejects one more")
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    void enforcesOpenRegionLimit() {
        final CodeWriter writer = CodeWriter.create();
        final MappedRegion[] regions = new MappedRegion[CodeWriter.MAX_OPEN_REGIONS];
        final Span span = Span.of(0, 0, 0);
        for (int index = 0; index < regions.length; index++) {
            regions[index] = writer.mapped(span);
        }

        assertThatIllegalStateException().isThrownBy(() -> writer.mapped(span))
                .withMessage("at most 65535 mapped regions may be open at once");
        for (int index = regions.length - 1; index >= 0; index--) {
            regions[index].close();
        }

        assertAll(
                () -> assertThat(writer.openRegions()).isZero(),
                () -> assertThat(writer.sourceMap().mappings()).hasSize(65_535));
    }

    @Test
    @DisplayName("writer inspection starts empty and factories retain options")
    void exposesInspectionState() {
        final CodeWriterOptions options = CodeWriterOptions.defaults().withIndentUnit("");
        final CodeWriter writer = CodeWriter.create(options);

        assertAll(
                () -> assertThat(writer.options()).isSameAs(options),
                () -> assertThat(writer.indentLevel()).isZero(),
                () -> assertThat(writer.openRegions()).isZero(),
                () -> assertThat(writer.length()).isZero(),
                () -> assertThat(writer.position()).isEqualTo(new OutputPosition(0, 0, 0)),
                () -> assertThat(writer.sourceMap().mappings()).isEqualTo(List.of()));
    }

    @Test
    @DisplayName("invalid option construction never reaches a writer")
    void rejectsInvalidOptionsBeforeCreation() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> CodeWriter.create(CodeWriterOptions.defaults().withMaxLength(-1)));
    }
}
