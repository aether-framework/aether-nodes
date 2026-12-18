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

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.lines.Continuation;
import de.splatgames.aether.nodes.kit.lines.IndentationContinuation;
import de.splatgames.aether.nodes.kit.lines.LineLimits;
import de.splatgames.aether.nodes.kit.lines.LineProblemKind;
import de.splatgames.aether.nodes.kit.lines.LogicalLine;
import de.splatgames.aether.nodes.kit.lines.LogicalLineReader;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies ordered line classification, exact ranges, malformed-input reports and structural configuration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LineClassifierTest {

    /**
     * Full-line and after-whitespace inline comment fixture.
     */
    @NotNull
    private static final CommentSyntax COMMENTS = CommentSyntax.builder()
            .lineComment("#")
            .lineComment(";")
            .inlineComment("#", CommentSyntax.InlineRule.AFTER_WHITESPACE)
            .inlineComment(";", CommentSyntax.InlineRule.AFTER_WHITESPACE)
            .build();

    /**
     * Entry fixture used by the specification examples.
     */
    @NotNull
    private static final EntrySyntax ENTRIES = EntrySyntax.builder()
            .delimiter("=")
            .delimiter(":")
            .quotes("\"")
            .quoteEscape('\\')
            .inlineComments(COMMENTS)
            .build();

    /**
     * Classifier containing all three ordinary shapes.
     */
    @NotNull
    private static final LineClassifier CLASSIFIER = LineClassifier.of(COMMENTS, SectionSyntax.brackets(), ENTRIES);

    @Test
    @DisplayName("blank comment section and entry rules run in documented order")
    void appliesRuleOrder() {
        assertAll(
                () -> assertThat(classify(CLASSIFIER, " \t ").shape()).isEqualTo(new LineShape.Blank()),
                () -> assertThat(classify(CLASSIFIER, "  # c").shape()).isEqualTo(new LineShape.Comment(
                        TextRange.of(2, 3), TextRange.of(4, 5))),
                () -> assertThat(classify(CLASSIFIER, "[s]").shape()).isEqualTo(new LineShape.Section(
                        TextRange.of(0, 3), TextRange.of(1, 2), null, true, null)),
                () -> assertThat(classify(CLASSIFIER, "k = v").shape()).isEqualTo(new LineShape.Entry(
                        TextRange.of(0, 1), TextRange.of(2, 3), TextRange.of(4, 5), null)));
    }

    @Test
    @DisplayName("closed and commented section headers expose exact ranges")
    void classifiesClosedSections() {
        final Verification plain = classify(CLASSIFIER, "[s]");
        final Verification commented = classify(CLASSIFIER, "[ s ] ; c");
        final Verification trailing = classify(CLASSIFIER, "[a] x");
        final Verification allowed = classify(CLASSIFIER, "[a] # c");
        final LineClassifier whitespaceOnly = LineClassifier.of(
                COMMENTS,
                SectionSyntax.builder().trailing(SectionSyntax.Trailing.WHITESPACE_ONLY).build(),
                null);
        final Verification forbidden = classify(whitespaceOnly, "[a] # c");

        assertAll(
                () -> assertThat(plain.shape()).isEqualTo(new LineShape.Section(
                        TextRange.of(0, 3), TextRange.of(1, 2), null, true, null)),
                () -> assertThat(plain.problems()).isEmpty(),
                () -> assertThat(commented.shape()).isEqualTo(new LineShape.Section(
                        TextRange.of(0, 5), TextRange.of(2, 3), null, true, TextRange.of(6, 9))),
                () -> assertThat(commented.problems()).isEmpty(),
                () -> assertThat(trailing.problems()).containsExactly("TEXT_AFTER_SECTION 4..5"),
                () -> assertThat(allowed.shape()).isEqualTo(new LineShape.Section(
                        TextRange.of(0, 3), TextRange.of(1, 2), null, true, TextRange.of(4, 7))),
                () -> assertThat(allowed.problems()).isEmpty(),
                () -> assertThat(forbidden.problems()).containsExactly("TEXT_AFTER_SECTION 4..7"));
    }

    @Test
    @DisplayName("unterminated and empty section headers remain section shapes with one specific report")
    void classifiesMalformedSections() {
        final Verification unterminated = classify(CLASSIFIER, "[a");
        final Verification empty = classify(CLASSIFIER, "[]");

        assertAll(
                () -> assertThat(unterminated.shape()).isEqualTo(new LineShape.Section(
                        TextRange.of(0, 2), TextRange.of(1, 2), null, false, null)),
                () -> assertThat(unterminated.problems()).containsExactly("UNTERMINATED_SECTION 0..2"),
                () -> assertThat(empty.shape()).isEqualTo(new LineShape.Section(
                        TextRange.of(0, 2), TextRange.of(1, 1), null, true, null)),
                () -> assertThat(empty.problems()).containsExactly("EMPTY_SECTION_NAME 0..2"));
    }

    @Test
    @DisplayName("an opening token ending in blank keeps an unterminated section well-formed")
    void classifiesUnterminatedSectionWithTrailingBlankInOpeningToken() {
        final SectionSyntax syntax = SectionSyntax.builder().delimiters("[ ", "]").build();
        final LineClassifier classifier = LineClassifier.of(null, syntax, null);
        final Verification space = classify(classifier, "[ ");
        final Verification tab = classify(classifier, "[ \t");

        assertAll(
                () -> assertThat(space.shape()).isEqualTo(new LineShape.Section(
                        TextRange.of(0, 1), TextRange.of(1, 1), null, false, null)),
                () -> assertThat(space.problems()).containsExactly("UNTERMINATED_SECTION 0..1"),
                () -> assertThat(tab.shape()).isEqualTo(new LineShape.Section(
                        TextRange.of(0, 1), TextRange.of(1, 1), null, false, null)),
                () -> assertThat(tab.problems()).containsExactly("UNTERMINATED_SECTION 0..1"));
    }

    @Test
    @DisplayName("quoted section qualifiers stay raw and hide closing tokens until their quote closes")
    void classifiesSectionQualifiers() {
        final SectionSyntax qualified = SectionSyntax.builder().quotedQualifier('"', '\\').build();
        final LineClassifier classifier = LineClassifier.of(COMMENTS, qualified, null);
        final Verification escaped = classify(classifier, "[a \"b\\\"c\"]");
        final Verification stray = classify(classifier, "[a \"b\" c]");
        final Verification qualifierClosed = classify(classifier, "[a \"b\"");
        final Verification qualifierClosedWithText = classify(classifier, "[a \"b\" c");
        final Verification unclosed = classify(classifier, "[a \"b]");
        final Verification noName = classify(classifier, "[ \"q\"]");
        final Verification orderedProblems = classify(classifier, "[ \"q\" x] y");

        assertAll(
                () -> assertThat(escaped.shape()).isEqualTo(new LineShape.Section(
                        TextRange.of(0, 10), TextRange.of(1, 2), TextRange.of(4, 8), true, null)),
                () -> assertThat(escaped.problems()).isEmpty(),
                () -> assertThat(stray.shape()).isEqualTo(new LineShape.Section(
                        TextRange.of(0, 9), TextRange.of(1, 2), TextRange.of(4, 5), true, null)),
                () -> assertThat(stray.problems()).containsExactly("TEXT_AFTER_SECTION 7..8"),
                () -> assertThat(qualifierClosed.shape()).isEqualTo(new LineShape.Section(
                        TextRange.of(0, 6), TextRange.of(1, 2), TextRange.of(4, 5), false, null)),
                () -> assertThat(qualifierClosedWithText.shape()).isEqualTo(new LineShape.Section(
                        TextRange.of(0, 8), TextRange.of(1, 2), TextRange.of(4, 5), false, null)),
                () -> assertThat(unclosed.shape()).isEqualTo(new LineShape.Section(
                        TextRange.of(0, 6), TextRange.of(1, 2), TextRange.of(4, 6), false, null)),
                () -> assertThat(unclosed.problems()).containsExactly("UNTERMINATED_SECTION 0..6"),
                () -> assertThat(noName.problems()).containsExactly("EMPTY_SECTION_NAME 0..6"),
                () -> assertThat(orderedProblems.problems()).containsExactly(
                        "EMPTY_SECTION_NAME 0..8",
                        "TEXT_AFTER_SECTION 6..7",
                        "TEXT_AFTER_SECTION 9..10"));
    }

    @Test
    @DisplayName("multi-character section delimiters remain bounded by the classified range")
    void classifiesBoundedSectionDelimiters() {
        final SectionSyntax syntax = SectionSyntax.builder().delimiters("[[", "]]").build();
        final LineClassifier classifier = LineClassifier.of(null, syntax, null);
        final Verification closed = classify(classifier, "[[a]]");
        final Verification unclosed = classify(classifier, "[[a]");
        final List<String> boundedProblems = new ArrayList<>();
        final LineShape bounded = classifier.classify(
                "[[a]]", 0, 1, recording(boundedProblems));

        assertAll(
                () -> assertThat(closed.shape()).isEqualTo(new LineShape.Section(
                        TextRange.of(0, 5), TextRange.of(2, 3), null, true, null)),
                () -> assertThat(unclosed.problems()).containsExactly("UNTERMINATED_SECTION 0..4"),
                () -> assertThat(bounded).isEqualTo(new LineShape.Unrecognized(TextRange.of(0, 1))),
                () -> assertThat(boundedProblems).containsExactly("UNRECOGNIZED_LINE 0..1"));
    }

    @Test
    @DisplayName("entry scanning chooses the first offset and longest delimiter there")
    void classifiesEntryDelimiters() {
        final Verification equalsInValue = classify(CLASSIFIER, "passwd : abc=def");
        final Verification firstPosition = classify(CLASSIFIER, "a:b = c");
        final EntrySyntax longest = EntrySyntax.builder().delimiter(":").delimiter(":=").build();
        final Verification longestMatch = classify(LineClassifier.of(null, null, longest), "a := b");
        final LineClassifier spaceDelimited = LineClassifier.of(null, null, EntrySyntax.delimiters(" "));
        final Verification space = classify(spaceDelimited, "key   value");
        final Verification trailingSpace = classify(spaceDelimited, "key ");
        final LineClassifier trailingBlankDelimited = LineClassifier.of(null, null, EntrySyntax.delimiters(": "));
        final Verification trailingBlank = classify(trailingBlankDelimited, "k: ");

        assertAll(
                () -> assertThat(equalsInValue.shape()).isEqualTo(new LineShape.Entry(
                        TextRange.of(0, 6), TextRange.of(7, 8), TextRange.of(9, 16), null)),
                () -> assertThat(firstPosition.shape()).isEqualTo(new LineShape.Entry(
                        TextRange.of(0, 1), TextRange.of(1, 2), TextRange.of(2, 7), null)),
                () -> assertThat(longestMatch.shape()).isEqualTo(new LineShape.Entry(
                        TextRange.of(0, 1), TextRange.of(2, 4), TextRange.of(5, 6), null)),
                () -> assertThat(space.shape()).isEqualTo(new LineShape.Entry(
                        TextRange.of(0, 3), TextRange.of(3, 4), TextRange.of(6, 11), null)),
                () -> assertThat(trailingSpace.shape()).isEqualTo(new LineShape.Entry(
                        TextRange.of(0, 3), TextRange.of(3, 4), TextRange.of(4, 4), null)),
                () -> assertThat(trailingSpace.problems()).isEmpty(),
                () -> assertThat(trailingBlank.shape()).isEqualTo(new LineShape.Entry(
                        TextRange.of(0, 1), TextRange.of(1, 3), TextRange.of(3, 3), null)),
                () -> assertThat(trailingBlank.problems()).isEmpty());
    }

    @Test
    @DisplayName("rejected empty and bare keys produce only their specific problem")
    void rejectsKeysByPolicy() {
        final Verification empty = classify(CLASSIFIER, "= v");
        final Verification bare = classify(CLASSIFIER, "key");
        final EntrySyntax allowed = EntrySyntax.builder()
                .delimiter("=")
                .bareKeys(EntrySyntax.BareKeys.ALLOW)
                .emptyKeys(EntrySyntax.EmptyKeys.ALLOW)
                .build();
        final Verification emptyAllowed = classify(LineClassifier.of(null, null, allowed), "= v");
        final Verification bareAllowed = classify(LineClassifier.of(null, null, allowed), "key");

        assertAll(
                () -> assertThat(empty.shape()).isEqualTo(new LineShape.Unrecognized(TextRange.of(0, 3))),
                () -> assertThat(empty.problems()).containsExactly("EMPTY_KEY 0..1"),
                () -> assertThat(bare.shape()).isEqualTo(new LineShape.Unrecognized(TextRange.of(0, 3))),
                () -> assertThat(bare.problems()).containsExactly("BARE_KEY 0..3"),
                () -> assertThat(emptyAllowed.shape()).isEqualTo(new LineShape.Entry(
                        TextRange.of(0, 0), TextRange.of(0, 1), TextRange.of(2, 3), null)),
                () -> assertThat(emptyAllowed.problems()).isEmpty(),
                () -> assertThat(bareAllowed.shape()).isEqualTo(new LineShape.Entry(
                        TextRange.of(0, 3), null, null, null)),
                () -> assertThat(bareAllowed.problems()).isEmpty());
    }

    @Test
    @DisplayName("inline comments respect whitespace and a leading quote run")
    void classifiesEntryCommentsAndQuotes() {
        final Verification url = classify(CLASSIFIER, "url = http://h/#x");
        final Verification comment = classify(CLASSIFIER, "k = v #c");
        final Verification adjacent = classify(CLASSIFIER, "k=#c");
        final Verification quoted = classify(CLASSIFIER, "k = \"a;b\" ; c");
        final Verification emptyValue = classify(CLASSIFIER, "k = # c");
        final Verification noValue = classify(CLASSIFIER, "k =");

        assertAll(
                () -> assertThat(url.shape()).isEqualTo(new LineShape.Entry(
                        TextRange.of(0, 3), TextRange.of(4, 5), TextRange.of(6, 17), null)),
                () -> assertThat(comment.shape()).isEqualTo(new LineShape.Entry(
                        TextRange.of(0, 1), TextRange.of(2, 3), TextRange.of(4, 5), TextRange.of(6, 8))),
                () -> assertThat(adjacent.shape()).isEqualTo(new LineShape.Entry(
                        TextRange.of(0, 1), TextRange.of(1, 2), TextRange.of(2, 4), null)),
                () -> assertThat(quoted.shape()).isEqualTo(new LineShape.Entry(
                        TextRange.of(0, 1), TextRange.of(2, 3), TextRange.of(4, 9), TextRange.of(10, 13))),
                () -> assertThat(emptyValue.shape()).isEqualTo(new LineShape.Entry(
                        TextRange.of(0, 1), TextRange.of(2, 3), TextRange.of(4, 4), TextRange.of(4, 7))),
                () -> assertThat(noValue.shape()).isEqualTo(new LineShape.Entry(
                        TextRange.of(0, 1), TextRange.of(2, 3), TextRange.of(3, 3), null)));
    }

    @Test
    @DisplayName("a blank-only inline prefix does not turn trailing blanks into a comment")
    void ignoresTrailingBlanksForInlineCommentSearch() {
        final CommentSyntax blankPrefix = CommentSyntax.builder()
                .inlineComment(" ", CommentSyntax.InlineRule.ANYWHERE)
                .build();
        final EntrySyntax entries = EntrySyntax.builder().delimiter("=").inlineComments(blankPrefix).build();
        final Verification result = classify(LineClassifier.of(null, null, entries), "k=v\t ");

        assertAll(
                () -> assertThat(result.shape()).isEqualTo(new LineShape.Entry(
                        TextRange.of(0, 1), TextRange.of(1, 2), TextRange.of(2, 3), null)),
                () -> assertThat(result.problems()).isEmpty());
    }

    @Test
    @DisplayName("unterminated quotes swallow comments and quote escapes control closing")
    void classifiesQuotedValueEnds() {
        final Verification unterminated = classify(CLASSIFIER, "k = \"a # b");
        final Verification withEscape = classify(CLASSIFIER, "k = \"a\\\" # b\"");
        final EntrySyntax noEscape = EntrySyntax.builder()
                .delimiter("=")
                .delimiter(":")
                .quotes("\"")
                .inlineComments(COMMENTS)
                .build();
        final Verification withoutEscape = classify(LineClassifier.of(COMMENTS, null, noEscape), "k = \"a\\\" # b\"");
        final EntrySyntax apostrophe = ENTRIES.toBuilder().quotes("\"'").build();
        final Verification prose = classify(LineClassifier.of(COMMENTS, null, apostrophe), "msg = don't");

        assertAll(
                () -> assertThat(unterminated.shape()).isEqualTo(new LineShape.Entry(
                        TextRange.of(0, 1), TextRange.of(2, 3), TextRange.of(4, 10), null)),
                () -> assertThat(unterminated.problems()).containsExactly("UNTERMINATED_QUOTE 4..10"),
                () -> assertThat(withEscape.shape()).isEqualTo(new LineShape.Entry(
                        TextRange.of(0, 1), TextRange.of(2, 3), TextRange.of(4, 13), null)),
                () -> assertThat(withEscape.problems()).isEmpty(),
                () -> assertThat(withoutEscape.shape()).isEqualTo(new LineShape.Entry(
                        TextRange.of(0, 1), TextRange.of(2, 3), TextRange.of(4, 8), TextRange.of(9, 13))),
                () -> assertThat(prose.problems()).isEmpty(),
                () -> assertThat(prose.shape()).isEqualTo(new LineShape.Entry(
                        TextRange.of(0, 3), TextRange.of(4, 5), TextRange.of(6, 11), null)));
    }

    @Test
    @DisplayName("an inline prefix at content start becomes a comment shape")
    void classifiesInlineOnlyComment() {
        final CommentSyntax inlineOnly = CommentSyntax.builder()
                .inlineComment(";", CommentSyntax.InlineRule.ANYWHERE)
                .build();
        final EntrySyntax entries = EntrySyntax.builder().delimiter("=").inlineComments(inlineOnly).build();
        final Verification result = classify(LineClassifier.of(null, null, entries), "  ; c");

        assertAll(
                () -> assertThat(result.shape()).isEqualTo(new LineShape.Comment(
                        TextRange.of(2, 3), TextRange.of(4, 5))),
                () -> assertThat(result.problems()).isEmpty());
    }

    @Test
    @DisplayName("only spaces and tabs are trimmed and UTF-16 supplementary content stays intact")
    void retainsOtherWhitespaceAndSupplementaryContent() {
        final Verification wideSpace = classify(CLASSIFIER, "　k = v");
        final Verification formFeed = classify(CLASSIFIER, "\fk = v");
        final Verification emoji = classify(CLASSIFIER, "k = 😀");

        assertAll(
                () -> assertThat(wideSpace.shape()).isEqualTo(new LineShape.Entry(
                        TextRange.of(0, 2), TextRange.of(3, 4), TextRange.of(5, 6), null)),
                () -> assertThat(formFeed.shape()).isEqualTo(new LineShape.Entry(
                        TextRange.of(0, 2), TextRange.of(3, 4), TextRange.of(5, 6), null)),
                () -> assertThat(emoji.shape()).isEqualTo(new LineShape.Entry(
                        TextRange.of(0, 1), TextRange.of(2, 3), TextRange.of(4, 6), null)));
    }

    @Test
    @DisplayName("joined logical lines retain their joiner as value content")
    void classifiesLogicalJoinerContent() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("x.conf", "k =\n  a"));
        final Diagnostics diagnostics = Diagnostics.create();
        final LogicalLineReader reader = LogicalLineReader.open(
                unit, Continuation.indentation(), LineLimits.defaults(), diagnostics);
        final LogicalLine line = reader.next();
        final Verification result = classify(CLASSIFIER, line);

        assertAll(
                () -> assertThat(line.text()).isEqualTo("k =\na"),
                () -> assertThat(result.shape()).isEqualTo(new LineShape.Entry(
                        TextRange.of(0, 1), TextRange.of(2, 3), TextRange.of(3, 5), null)),
                () -> assertThat(result.problems()).isEmpty());
    }

    @Test
    @DisplayName("continued bare-key rejection applies only to logical lines")
    void rejectsContinuedBareLogicalKey() {
        final EntrySyntax entries = EntrySyntax.builder()
                .delimiter("=")
                .bareKeys(EntrySyntax.BareKeys.ALLOW)
                .rejectContinuedBareKeys(true)
                .build();
        final LineClassifier classifier = LineClassifier.of(null, null, entries);
        final IndentationContinuation continuation = IndentationContinuation.builder()
                .headPredicate((@NotNull final String text, final int start, final int end) -> true)
                .build();
        final LogicalLine line = LogicalLineReader.open(
                SourceUnit.standalone(SourceText.of("x.conf", "key\n  more")),
                continuation,
                LineLimits.defaults(),
                Diagnostics.create()).next();
        final Verification logical = classify(classifier, line);
        final Verification string = classify(classifier, line.text());

        assertAll(
                () -> assertThat(line.text()).isEqualTo("key\nmore"),
                () -> assertThat(logical.shape()).isEqualTo(new LineShape.Unrecognized(TextRange.of(0, 8))),
                () -> assertThat(logical.problems()).containsExactly("CONTINUED_BARE_KEY 0..8"),
                () -> assertThat(string.shape()).isEqualTo(new LineShape.Entry(
                        TextRange.of(0, 8), null, null, null)),
                () -> assertThat(string.problems()).isEmpty());
    }

    @Test
    @DisplayName("unrecognized reports only when sections or entries are configured")
    void reportsConfiguredUnrecognizedLines() {
        final Verification none = classify(LineClassifier.of(null, null, null), "x");
        final Verification commentsOnly = classify(LineClassifier.of(COMMENTS, null, null), "x");
        final Verification sections = classify(LineClassifier.of(null, SectionSyntax.brackets(), null), "x");

        assertAll(
                () -> assertThat(none.shape()).isEqualTo(new LineShape.Unrecognized(TextRange.of(0, 1))),
                () -> assertThat(none.problems()).isEmpty(),
                () -> assertThat(commentsOnly.problems()).isEmpty(),
                () -> assertThat(sections.problems()).containsExactly("UNRECOGNIZED_LINE 0..1"));
    }

    @Test
    @DisplayName("a sink exception propagates unchanged")
    void propagatesSinkFailure() {
        final IllegalStateException failure = new IllegalStateException("stop");
        final LineClassifier classifier = LineClassifier.of(null, SectionSyntax.brackets(), null);

        assertThatThrownBy(() -> classifier.classify("x", 0, 1,
                (@NotNull final LineProblemKind kind, final int start, final int end) -> {
                    throw failure;
                })).isSameAs(failure);
    }

    @Test
    @DisplayName("classification validates references and bounded ranges")
    void validatesArguments() {
        final LineClassifier classifier = LineClassifier.of(null, null, null);
        final LogicalLine line = LogicalLineReader.open(
                SourceUnit.standalone(SourceText.of("x.conf", "x")),
                Continuation.none(),
                LineLimits.defaults(),
                Diagnostics.create()).next();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> classifier.classify((String) null, 0, 0, LineProblemSink.ignoring()))
                        .withMessage("text"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> classifier.classify("", 0, 0, null))
                        .withMessage("problems"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> classifier.classify((LogicalLine) null, LineProblemSink.ignoring()))
                        .withMessage("line"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> classifier.classify(line, null))
                        .withMessage("problems"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LineProblemSink.ignoring().problem(null, 0, 1))
                        .withMessage("kind"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> classifier.classify("x", -1, 1, LineProblemSink.ignoring())),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> classifier.classify("x", 1, 0, LineProblemSink.ignoring())),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> classifier.classify("x", 0, 2, LineProblemSink.ignoring())));
    }

    @Test
    @DisplayName("classifier equality hash and summary include every optional syntax")
    void comparesStructurally() {
        final LineClassifier equal = LineClassifier.of(COMMENTS, SectionSyntax.brackets(), ENTRIES);
        final LineClassifier empty = LineClassifier.of(null, null, null);

        assertAll(
                () -> assertThat(CLASSIFIER).isEqualTo(equal),
                () -> assertThat(CLASSIFIER.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(CLASSIFIER).isNotEqualTo(empty),
                () -> assertThat(empty.toString())
                        .isEqualTo("LineClassifier[comments=none, sections=none, entries=none]"),
                () -> assertThat(LineProblemSink.ignoring()).isSameAs(LineProblemSink.ignoring()),
                () -> assertThat(LineProblemSink.ignoring().toString()).isEqualTo("INSTANCE"));
    }

    @Test
    @DisplayName("a two-hundred-thousand-unit line is classified in one bounded pass")
    void classifiesLongInputIteratively() {
        final String text = "a".repeat(200_000);
        final Verification result = classify(CLASSIFIER, text);

        assertAll(
                () -> assertThat(result.shape()).isEqualTo(
                        new LineShape.Unrecognized(TextRange.of(0, 200_000))),
                () -> assertThat(result.problems()).containsExactly("BARE_KEY 0..200000"));
    }

    /**
     * Classifies a complete string and records stable problem descriptions.
     *
     * @param classifier the classifier under test
     * @param text the complete classification input
     * @return the shape and ordered problem descriptions
     */
    @NotNull
    private static Verification classify(@NotNull final LineClassifier classifier, @NotNull final String text) {
        final List<String> problems = new ArrayList<>();
        final LineShape shape = classifier.classify(text, 0, text.length(), recording(problems));
        return new Verification(shape, problems);
    }

    /**
     * Classifies one logical line and records stable problem descriptions.
     *
     * @param classifier the classifier under test
     * @param line the logical classification input
     * @return the shape and ordered problem descriptions
     */
    @NotNull
    private static Verification classify(@NotNull final LineClassifier classifier, @NotNull final LogicalLine line) {
        final List<String> problems = new ArrayList<>();
        final LineShape shape = classifier.classify(line, recording(problems));
        return new Verification(shape, problems);
    }

    /**
     * Creates a sink that records kind and range without buffering inside production code.
     *
     * @param problems the mutable ordered destination
     * @return a recording sink
     */
    @NotNull
    private static LineProblemSink recording(@NotNull final List<String> problems) {
        return (@NotNull final LineProblemKind kind, final int start, final int end) ->
                problems.add(kind.name() + ' ' + start + ".." + end);
    }

    /**
     * Holds one shape and its ordered problem descriptions.
     *
     * @param shape the classified shape
     * @param problems the ordered problem descriptions
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Verification(@NotNull LineShape shape, @NotNull List<String> problems) {
    }
}
