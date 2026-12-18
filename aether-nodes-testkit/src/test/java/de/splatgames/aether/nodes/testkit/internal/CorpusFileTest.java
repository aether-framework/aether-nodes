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

package de.splatgames.aether.nodes.testkit.internal;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies corpus grammar, byte-preserving expectation splices and malformed-input totality.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CorpusFileTest {

    @Test
    @DisplayName("cases preserve file order attributes input and expected-section offsets")
    void parsesCasesAndOffsets() {
        final String text = """
                ===
                plain
                ===
                input
                ---
                expected
                ===|x
                custom
                :error
                ===|x
                line
                ---|x
                out
                """;
        final CorpusFile parsed = CorpusFile.parse(text, "cases.corpus");
        final CorpusFile.Case plain = parsed.cases().get(0);
        final CorpusFile.Case custom = parsed.cases().get(1);

        assertAll(
                () -> assertThat(parsed.text()).isEqualTo(text),
                () -> assertThat(parsed.cases()).extracting(CorpusFile.Case::name)
                        .containsExactly("plain", "custom"),
                () -> assertThat(plain.headerLine()).isEqualTo(1),
                () -> assertThat(plain.input()).isEqualTo("input"),
                () -> assertThat(plain.expected()).isEqualTo("expected\n"),
                () -> assertThat(text.substring(plain.expectedStart(), plain.expectedEnd()))
                        .isEqualTo("expected\n"),
                () -> assertThat(custom.suffix()).isEqualTo("x"),
                () -> assertThat(custom.expectErrors()).isTrue(),
                () -> assertThat(custom.input()).isEqualTo("line"),
                () -> assertThat(custom.expected()).isEqualTo("out\n"));
    }

    @Test
    @DisplayName("a custom suffix permits hyphen input and equals expected lines byte-exactly")
    void customSuffixRoundTripsReservedLines() {
        final String text = """
                ===|x
                reserved
                ===|x
                before
                ---
                after
                ---|x
                result
                ---
                ====
                """;
        final CorpusFile parsed = CorpusFile.parse(text, "reserved.corpus");
        final CorpusFile.Case item = parsed.cases().getFirst();

        assertAll(
                () -> assertThat(item.input()).isEqualTo("before\n---\nafter"),
                () -> assertThat(item.expected()).isEqualTo("result\n---\n====\n"),
                () -> assertThat(parsed.replaceExpectation("reserved", item.expected())).isEqualTo(text));
    }

    @Test
    @DisplayName("a custom suffix preserves a complete bare header block in expected text")
    void customSuffixPreservesCompleteBareHeaderBlock() {
        final String expected = "line\n===\nname\n===\n";
        final String text = """
                ===|x
                case
                ===|x
                in
                ---|x
                line
                ===
                name
                ===
                """;
        final CorpusFile parsed = CorpusFile.parse(text, "bare-header.corpus");

        assertAll(
                () -> assertThat(parsed.cases()).hasSize(1),
                () -> assertThat(parsed.cases().getFirst().expected()).isEqualTo(expected),
                () -> assertThat(parsed.replaceExpectation("case", expected)).isEqualTo(text));
    }

    @Test
    @DisplayName("a following case with the custom suffix remains a separate case")
    void parsesSuffixedCaseAfterSuffixedCase() {
        final CorpusFile parsed = CorpusFile.parse("""
                ===|x
                one
                ===|x
                a
                ---|x
                A
                ===|x
                two
                ===|x
                b
                ---|x
                B
                """, "mixed.corpus");

        assertThat(parsed.cases()).extracting(CorpusFile.Case::name).containsExactly("one", "two");
    }

    @Test
    @DisplayName("missing and empty expectations remain distinct")
    void distinguishesMissingAndEmptyExpectedSections() {
        final CorpusFile missing = CorpusFile.parse("===\nmissing\n===\ninput", "missing.corpus");
        final CorpusFile empty = CorpusFile.parse("===\nempty\n===\ninput\n---\n", "empty.corpus");
        final CorpusFile unterminated = CorpusFile.parse("===\nempty\n===\ninput\n---", "unterminated.corpus");

        assertAll(
                () -> assertThat(missing.cases().getFirst().expected()).isNull(),
                () -> assertThat(empty.cases().getFirst().expected()).isEmpty(),
                () -> assertThat(missing.replaceExpectation("missing", "actual\n"))
                        .isEqualTo("===\nmissing\n===\ninput\n---\nactual\n"),
                () -> assertThat(empty.replaceExpectation("empty", "actual\n"))
                        .isEqualTo("===\nempty\n===\ninput\n---\nactual\n"),
                () -> assertThat(unterminated.replaceExpectation("empty", "actual\n"))
                        .isEqualTo("===\nempty\n===\ninput\n---\nactual\n"));
    }

    @Test
    @DisplayName("insertion before a following case preserves both headers")
    void insertsBeforeFollowingCase() {
        final String text = "===\none\n===\na\n===\ntwo\n===\nb\n---\nb-out\n";
        final CorpusFile parsed = CorpusFile.parse(text, "two.corpus");

        assertThat(parsed.replaceExpectation("one", "a-out\n")).isEqualTo(
                "===\none\n===\na\n---\na-out\n===\ntwo\n===\nb\n---\nb-out\n");
    }

    @Test
    @DisplayName("input drops exactly one trailing line feed and preserves trailing spaces")
    void normalizesInputBoundaryOnly() {
        final CorpusFile parsed = CorpusFile.parse(
                "===\ncase\n===\na  \n\n---\nvalue\n",
                "input.corpus");

        assertThat(parsed.cases().getFirst().input()).isEqualTo("a  \n");
    }

    @Test
    @DisplayName("expected text collapses trailing blank lines to one line feed")
    void normalizesExpectedTrailingLines() {
        final CorpusFile parsed = CorpusFile.parse(
                "===\ncase\n===\na\n---\nvalue\n\n\n",
                "expected.corpus");

        assertAll(
                () -> assertThat(parsed.cases().getFirst().expected()).isEqualTo("value\n"),
                () -> assertThat(parsed.replaceExpectation("case", "value\n"))
                        .isEqualTo("===\ncase\n===\na\n---\nvalue\n"));
    }

    @Test
    @DisplayName("skip error and ok attributes are validated independently of node creation")
    void parsesAndValidatesAttributes() {
        final CorpusFile parsed = CorpusFile.parse(
                "===\nskipped\n:skip\n:error\n===\na\n---\nx\n",
                "attrs.corpus");

        assertAll(
                () -> assertThat(parsed.cases().getFirst().skip()).isTrue(),
                () -> assertThat(parsed.cases().getFirst().expectErrors()).isTrue(),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> CorpusFile.parse(
                        "===\nx\n:error\n:ok\n===\na",
                        "attrs.corpus")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> CorpusFile.parse(
                        "===\nx\n:skip\n:skip\n===\na",
                        "attrs.corpus")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> CorpusFile.parse(
                        "===\nx\n:bogus\n===\na",
                        "attrs.corpus")));
    }

    @Test
    @DisplayName("headers names and leading content reject malformed structures with source lines")
    void rejectsMalformedCaseStructure() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CorpusFile.parse("text", "bad.corpus"))
                        .withMessageStartingWith("bad.corpus:1:"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CorpusFile.parse("===\n\n===", "bad.corpus"))
                        .withMessageStartingWith("bad.corpus:2:"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CorpusFile.parse("======\nx\n===\na", "bad.corpus"))
                        .withMessageContaining("closing case header"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CorpusFile.parse(
                                "===\nx\n===\na\n===\nx\n===\nb",
                                "bad.corpus"))
                        .withMessageContaining("first declared"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CorpusFile.parse("===\nx\n===\na\n---\n====", "bad.corpus")));
    }

    @Test
    @DisplayName("a carriage return anywhere rejects the complete file at its physical line")
    void rejectsCarriageReturns() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> CorpusFile.parse("\n===\r\nx", "cr.corpus"))
                .withMessage("cr.corpus:2: corpus files must use LF line endings");
    }

    @Test
    @DisplayName("empty and blank-only files contain no cases")
    void permitsNoCases() {
        assertAll(
                () -> assertThat(CorpusFile.parse("", "empty").cases()).isEmpty(),
                () -> assertThat(CorpusFile.parse("\n\n", "blank").cases()).isEmpty());
    }

    @Test
    @DisplayName("the per-file case limit accepts the boundary and rejects one case more")
    void enforcesCaseLimit() {
        final String atLimit = corpusCases(de.splatgames.aether.nodes.testkit.corpus.Corpus.MAX_CASES_PER_FILE);

        assertThat(CorpusFile.parse(atLimit, "limit.corpus").cases())
                .hasSize(de.splatgames.aether.nodes.testkit.corpus.Corpus.MAX_CASES_PER_FILE);
        assertThatIllegalArgumentException().isThrownBy(() -> CorpusFile.parse(
                atLimit + "===\nover\n===\n",
                "limit.corpus")).withMessageContaining("more than 100000 cases");
    }

    @Test
    @DisplayName("replace expectation validates names and arguments")
    void validatesReplacementArguments() {
        final CorpusFile parsed = CorpusFile.parse("===\nx\n===\na", "case.corpus");

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(
                        () -> CorpusFile.parse(null, "case.corpus")).withMessage("text"),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> CorpusFile.parse("", null)).withMessage("name"),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> parsed.replaceExpectation(null, "")).withMessage("caseName"),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> parsed.replaceExpectation("x", null)).withMessage("expected"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> parsed.replaceExpectation("missing", "")));
    }

    /**
     * Creates a sequence of empty uniquely named cases for limit testing.
     *
     * @param count number of cases
     * @return LF-only corpus source
     */
    @NotNull
    private static String corpusCases(final int count) {
        final StringBuilder text = new StringBuilder(count * 20);
        for (int index = 0; index < count; index++) {
            text.append("===\ncase-").append(index).append("\n===\n");
        }
        return text.toString();
    }

    @FuzzTest
    @DisplayName("arbitrary corpus text returns consistent splice ranges or a syntax failure")
    void parseIsTotal(@NotNull final FuzzedDataProvider data) {
        final String text = data.consumeRemainingAsString();

        try {
            final CorpusFile parsed = CorpusFile.parse(text, "fuzz");
            final Set<String> names = new HashSet<>();
            for (final CorpusFile.Case item : parsed.cases()) {
                assertAll(
                        () -> assertThat(item.name()).isNotBlank(),
                        () -> assertThat(names.add(item.name())).isTrue(),
                        () -> assertThat(item.expectedStart()).isBetween(0, text.length()),
                        () -> assertThat(item.expectedEnd()).isBetween(item.expectedStart(), text.length()));
            }
        } catch (final IllegalArgumentException expected) {
            assertThat(expected).isNotNull();
        }
    }
}
