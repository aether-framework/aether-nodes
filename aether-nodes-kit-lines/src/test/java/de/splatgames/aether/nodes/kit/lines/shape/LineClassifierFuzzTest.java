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

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.lines.Continuation;
import de.splatgames.aether.nodes.kit.lines.LineFormat;
import de.splatgames.aether.nodes.kit.lines.LineProblemKind;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes deterministic range-safe classification and complete line-format reads over a bounded alphabet.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LineClassifierFuzzTest {

    /**
     * Text atoms selected by arbitrary byte values.
     */
    @NotNull
    private static final String[] ALPHABET = {
            "a", " ", "\t", "#", ";", "=", ":", "[", "]", "\"", "\\", "\n", "😀"
    };

    /**
     * Shared full-line and after-whitespace inline comments.
     */
    @NotNull
    private static final CommentSyntax COMMENTS = CommentSyntax.builder()
            .lineComment("#")
            .lineComment(";")
            .inlineComment("#", CommentSyntax.InlineRule.AFTER_WHITESPACE)
            .inlineComment(";", CommentSyntax.InlineRule.AFTER_WHITESPACE)
            .build();

    /**
     * Shared entry fixture with quotes and overlapping delimiters.
     */
    @NotNull
    private static final EntrySyntax ENTRIES = EntrySyntax.builder()
            .delimiter("=")
            .delimiter(":")
            .delimiter(":=")
            .bareKeys(EntrySyntax.BareKeys.ALLOW)
            .quotes("\"")
            .quoteEscape('\\')
            .inlineComments(COMMENTS)
            .rejectContinuedBareKeys(true)
            .build();

    /**
     * Four fixed classifier configurations selected by the first byte.
     */
    @NotNull
    private static final LineClassifier[] CLASSIFIERS = {
            LineClassifier.of(null, null, null),
            LineClassifier.of(COMMENTS, SectionSyntax.brackets(), ENTRIES),
            LineClassifier.of(COMMENTS,
                    SectionSyntax.builder().quotedQualifier('"', '\\').build(), ENTRIES),
            LineClassifier.of(null, null, EntrySyntax.builder()
                    .delimiter("=")
                    .inlineComments(CommentSyntax.builder()
                            .inlineComment(";", CommentSyntax.InlineRule.ANYWHERE)
                            .build())
                    .build())
    };

    /**
     * Three fixed line formats selected by the first byte.
     */
    @NotNull
    private static final LineFormat[] FORMATS = {
            LineFormat.plain(),
            LineFormat.builder()
                    .continuation(Continuation.backslash())
                    .comments(COMMENTS)
                    .sections(SectionSyntax.brackets())
                    .entries(ENTRIES)
                    .build(),
            LineFormat.builder()
                    .continuation(Continuation.indentation())
                    .comments(COMMENTS)
                    .sections(SectionSyntax.brackets())
                    .entries(ENTRIES)
                    .build()
    };

    /**
     * Classpath root for committed classifier seeds.
     */
    @NotNull
    private static final String CLASSIFY_SEEDS = "LineClassifierFuzzTestInputs/classifiesArbitraryText/";

    /**
     * Classpath root for committed line-format seeds.
     */
    @NotNull
    private static final String READ_SEEDS = "LineClassifierFuzzTestInputs/readsArbitraryFormats/";

    @FuzzTest
    @DisplayName("arbitrary bounded text classifies deterministically with valid ordered ranges")
    void classifiesArbitraryText(@NotNull final byte[] input) {
        final ClassificationInput decoded = decodeClassification(input);
        final Verification first = classify(decoded);
        final Verification second = classify(decoded);

        if (!first.equals(second)) {
            throw new AssertionError("classification is not deterministic");
        }
        verifyShape(decoded.text(), decoded.start(), decoded.end(), first.shape());
        int previous = decoded.start();
        for (final Problem problem : first.problems()) {
            if (problem.start() < decoded.start()
                    || problem.start() >= problem.end()
                    || problem.end() > decoded.end()
                    || problem.start() < previous) {
                throw new AssertionError("invalid or unordered problem range: " + problem);
            }
            previous = problem.start();
        }
    }

    @FuzzTest
    @DisplayName("arbitrary physical text reads deterministically with source-contained diagnostics")
    void readsArbitraryFormats(@NotNull final byte[] input) {
        final ReadInput decoded = decodeRead(input);
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("fuzz.conf", decoded.text()));
        final Diagnostics firstDiagnostics = Diagnostics.create();
        final List<ClassifiedLine> first = decoded.format().readAll(unit, firstDiagnostics);
        final DiagnosticList firstResult = firstDiagnostics.finish();
        final Diagnostics secondDiagnostics = Diagnostics.create();
        final List<ClassifiedLine> second = decoded.format().readAll(unit, secondDiagnostics);
        final DiagnosticList secondResult = secondDiagnostics.finish();

        if (!first.equals(second) || !firstResult.equals(secondResult)) {
            throw new AssertionError("line-format read is not deterministic");
        }
        for (int index = 0; index < first.size(); index++) {
            final ClassifiedLine line = first.get(index);
            if (line.line().index() != index) {
                throw new AssertionError("logical line index is not contiguous: " + line.line().index());
            }
            verifyShape(line.line().text(), 0, line.line().length(), line.shape());
        }
        for (final Diagnostic diagnostic : firstResult) {
            for (final Label label : diagnostic.labels()) {
                if (!label.span().unit().equals(unit.id())
                        || label.span().start() < 0
                        || label.span().start() > label.span().end()
                        || label.span().end() > unit.text().length()) {
                    throw new AssertionError("diagnostic span escaped the source: " + label.span());
                }
            }
        }
    }

    @Test
    @DisplayName("committed classifier seeds reach qualifier quote comment bare-key and empty shapes")
    void classifierSeedsReachExpectedShapes() {
        final Verification section = classify(decodeClassification(readSeed(CLASSIFY_SEEDS, "section-qualifier")));
        final Verification entry = classify(decodeClassification(readSeed(CLASSIFY_SEEDS, "quoted-comment")));
        final Verification bare = classify(decodeClassification(readSeed(CLASSIFY_SEEDS, "bare-key")));
        final Verification empty = classify(decodeClassification(readSeed(CLASSIFY_SEEDS, "empty")));

        assertAll(
                () -> assertThat(section.shape()).isInstanceOf(LineShape.Section.class),
                () -> assertThat(((LineShape.Section) section.shape()).qualifier()).isNotNull(),
                () -> assertThat(entry.shape()).isInstanceOf(LineShape.Entry.class),
                () -> assertThat(((LineShape.Entry) entry.shape()).comment()).isNotNull(),
                () -> assertThat(bare.shape()).isInstanceOf(LineShape.Entry.class),
                () -> assertThat(((LineShape.Entry) bare.shape()).delimiter()).isNull(),
                () -> assertThat(empty.shape()).isEqualTo(new LineShape.Blank()));
    }

    @Test
    @DisplayName("committed format seeds reach backslash and indentation continuation shapes")
    void formatSeedsReachExpectedShapes() {
        final ReadInput backslash = decodeRead(readSeed(READ_SEEDS, "backslash"));
        final ReadInput indentation = decodeRead(readSeed(READ_SEEDS, "indentation"));
        final List<ClassifiedLine> backslashLines = backslash.format().readAll(
                SourceUnit.standalone(SourceText.of("backslash.conf", backslash.text())), Diagnostics.create());
        final List<ClassifiedLine> indentationLines = indentation.format().readAll(
                SourceUnit.standalone(SourceText.of("indent.conf", indentation.text())), Diagnostics.create());

        assertAll(
                () -> assertThat(backslashLines).hasSize(1),
                () -> assertThat(backslashLines.getFirst().line().pieceCount()).isEqualTo(2),
                () -> assertThat(indentationLines).hasSize(1),
                () -> assertThat(indentationLines.getFirst().line().pieceCount()).isEqualTo(2));
    }

    /**
     * Classifies one decoded range and records immutable problem values.
     *
     * @param decoded the text, range and classifier
     * @return the shape and ordered problems
     */
    @NotNull
    private static Verification classify(@NotNull final ClassificationInput decoded) {
        final List<Problem> problems = new ArrayList<>();
        final LineShape shape = decoded.classifier().classify(
                decoded.text(), decoded.start(), decoded.end(),
                (@NotNull final LineProblemKind kind, final int start, final int end) ->
                        problems.add(new Problem(kind, start, end)));
        return new Verification(shape, List.copyOf(problems));
    }

    /**
     * Decodes arbitrary bytes into one classifier and a valid bounded range.
     *
     * @param input the arbitrary bytes
     * @return a bounded classification input
     */
    @NotNull
    private static ClassificationInput decodeClassification(@NotNull final byte[] input) {
        Objects.requireNonNull(input, "input");
        final int classifierIndex = input.length == 0
                ? 0
                : Byte.toUnsignedInt(input[0]) % CLASSIFIERS.length;
        final String text = decodeText(input, 3);
        final int firstSelector = input.length < 2 ? 0 : Byte.toUnsignedInt(input[1]);
        final int secondSelector = input.length < 3 ? 0 : Byte.toUnsignedInt(input[2]);
        final int first = text.isEmpty() ? 0 : firstSelector % (text.length() + 1);
        final int second = text.isEmpty() ? 0 : secondSelector % (text.length() + 1);
        final int start = Math.min(first, second);
        final int end = Math.max(first, second);
        return new ClassificationInput(text, start, end, CLASSIFIERS[classifierIndex]);
    }

    /**
     * Decodes arbitrary bytes into one fixed line format and complete physical text.
     *
     * @param input the arbitrary bytes
     * @return the selected format and decoded text
     */
    @NotNull
    private static ReadInput decodeRead(@NotNull final byte[] input) {
        Objects.requireNonNull(input, "input");
        final int formatIndex = input.length == 0 ? 0 : Byte.toUnsignedInt(input[0]) % FORMATS.length;
        return new ReadInput(decodeText(input, 1), FORMATS[formatIndex]);
    }

    /**
     * Maps bytes to the bounded text alphabet without loading Jazzer's driver implementation.
     *
     * @param input the arbitrary bytes
     * @param start the first byte interpreted as text
     * @return decoded UTF-16 text
     */
    @NotNull
    private static String decodeText(@NotNull final byte[] input, final int start) {
        final StringBuilder text = new StringBuilder(Math.max(0, input.length - start));
        for (int index = start; index < input.length; index++) {
            text.append(ALPHABET[Byte.toUnsignedInt(input[index]) % ALPHABET.length]);
        }
        return text.toString();
    }

    /**
     * Verifies every component range and shape-specific invariant.
     *
     * @param text the complete classified text
     * @param start the inclusive classification start
     * @param end the exclusive classification end
     * @param shape the returned shape
     */
    private static void verifyShape(@NotNull final String text,
            final int start,
            final int end,
            @NotNull final LineShape shape
    ) {
        switch (shape) {
            case LineShape.Blank _ -> {
                for (int offset = start; offset < end; offset++) {
                    final char character = text.charAt(offset);
                    if (character != ' ' && character != '\t') {
                        throw new AssertionError("blank shape contains content at " + offset);
                    }
                }
            }
            case LineShape.Comment comment -> {
                verifyRange(comment.marker(), start, end);
                verifyRange(comment.body(), start, end);
                int contentStart = start;
                while (contentStart < end
                        && (text.charAt(contentStart) == ' ' || text.charAt(contentStart) == '\t')) {
                    contentStart++;
                }
                if (comment.marker().start() != contentStart) {
                    throw new AssertionError("comment marker does not begin at content start");
                }
            }
            case LineShape.Section section -> {
                verifyRange(section.whole(), start, end);
                verifyRange(section.name(), start, end);
                verifyNullableRange(section.qualifier(), start, end);
                verifyNullableRange(section.comment(), start, end);
            }
            case LineShape.Entry entry -> {
                verifyRange(entry.key(), start, end);
                verifyNullableRange(entry.delimiter(), start, end);
                verifyNullableRange(entry.value(), start, end);
                verifyNullableRange(entry.comment(), start, end);
            }
            case LineShape.Unrecognized unrecognized -> verifyRange(unrecognized.content(), start, end);
        }
    }

    /**
     * Verifies one required range lies within its classified bounds.
     *
     * @param range the shape range
     * @param start the classification start
     * @param end the classification end
     */
    private static void verifyRange(@NotNull final TextRange range, final int start, final int end) {
        if (range.start() < start || range.start() > range.end() || range.end() > end) {
            throw new AssertionError("shape range escaped classified input: " + range);
        }
    }

    /**
     * Verifies one optional range when present.
     *
     * @param range the optional shape range
     * @param start the classification start
     * @param end the classification end
     */
    private static void verifyNullableRange(@Nullable final TextRange range,
            final int start,
            final int end
    ) {
        if (range != null) {
            verifyRange(range, start, end);
        }
    }

    /**
     * Reads one committed replay seed from a classpath directory.
     *
     * @param directory the method-specific classpath directory
     * @param name the seed file name
     * @return the exact seed bytes
     * @throws AssertionError if the seed is absent or unreadable
     */
    @NotNull
    private static byte[] readSeed(@NotNull final String directory, @NotNull final String name) {
        final String path = directory + name;
        try (InputStream input = Objects.requireNonNull(
                LineClassifierFuzzTest.class.getResourceAsStream(path), "missing fuzz seed: " + path)) {
            return input.readAllBytes();
        } catch (final IOException exception) {
            throw new AssertionError("cannot read fuzz seed: " + path, exception);
        }
    }

    /**
     * Holds one bounded classifier input.
     *
     * @param text the decoded complete text
     * @param start the inclusive classified start
     * @param end the exclusive classified end
     * @param classifier the selected classifier
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ClassificationInput(@NotNull String text,
            int start,
            int end,
            @NotNull LineClassifier classifier
    ) {
    }

    /**
     * Holds one line-format fuzz input.
     *
     * @param text the decoded physical text
     * @param format the selected fixed format
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ReadInput(@NotNull String text, @NotNull LineFormat format) {
    }

    /**
     * Holds one classification problem and its non-empty range.
     *
     * @param kind the problem kind
     * @param start the inclusive offset
     * @param end the exclusive offset
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Problem(@NotNull LineProblemKind kind, int start, int end) {
    }

    /**
     * Holds one deterministic classification result.
     *
     * @param shape the returned shape
     * @param problems the ordered problem list
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Verification(@NotNull LineShape shape, @NotNull List<Problem> problems) {
    }
}
