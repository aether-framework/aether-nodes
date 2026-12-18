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

package de.splatgames.aether.nodes.parse;

import de.splatgames.aether.nodes.kind.KindRegistry;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded expected-set recording, rendering and checkpoint snapshots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExpectedSetTest {

    @Test
    @DisplayName("kinds, sets and labels render once in record order")
    void rendersDistinctExpectationsInRecordOrder() {
        final ExpectedSet expected = expectedSet();
        expected.recordKind(TestParsers.kind(ParseKind.IDENT).id());
        expected.recordKind(TestParsers.kind(ParseKind.IDENT).id());
        expected.recordSet(KindSet.of(TestParsers.kind(ParseKind.IDENT),
                TestParsers.kind(ParseKind.PLUS), TestParsers.kind(ParseKind.SEMI)));
        expected.recordLabel("expression");
        expected.recordLabel("expression");

        assertThat(describe(expected)).isEqualTo("ident, `+`, `;` or expression");
    }

    @Test
    @DisplayName("join rules render one, two, three and more than eight items literally")
    void appliesJoinRules() {
        final ExpectedSet one = expectedSet();
        one.recordLabel("a");
        final ExpectedSet two = expectedSet();
        two.recordLabel("a");
        two.recordLabel("b");
        final ExpectedSet three = expectedSet();
        three.recordLabel("a");
        three.recordLabel("b");
        three.recordLabel("c");
        final ExpectedSet nine = expectedSet();
        nine.recordSet(KindSet.of(
                TestParsers.kind(ParseKind.IDENT), TestParsers.kind(ParseKind.NUMBER),
                TestParsers.kind(ParseKind.PLUS), TestParsers.kind(ParseKind.STAR),
                TestParsers.kind(ParseKind.GT), TestParsers.kind(ParseKind.SHIFT_RIGHT),
                TestParsers.kind(ParseKind.L_PAREN), TestParsers.kind(ParseKind.R_PAREN),
                TestParsers.kind(ParseKind.SEMI)));

        assertAll(
                () -> assertThat(describe(one)).isEqualTo("a"),
                () -> assertThat(describe(two)).isEqualTo("a or b"),
                () -> assertThat(describe(three)).isEqualTo("a, b or c"),
                () -> assertThat(describe(nine)).isEqualTo(
                        "ident, number, `+`, `*`, `>`, `>>`, `(`, `)` or 1 more"));
    }


    @Test
    @DisplayName("join rules retain separator text inside the final label")
    void retainsSeparatorTextInsideFinalLabel() {
        final ExpectedSet expected = expectedSet();
        expected.recordLabel("a");
        expected.recordLabel("b");
        expected.recordLabel("c, d");

        assertThat(describe(expected)).isEqualTo("a, b or c, d");
    }


    @Test
    @DisplayName("label and set caps and the total entry cap never throw")
    void enforcesBounds() {
        final ExpectedSet labels = expectedSet();
        for (int index = 0; index < 12; index++) {
            labels.recordLabel("label" + index);
        }
        final ExpectedSet entries = expectedSet();
        for (int index = 0; index < ParseKind.KINDS.registry().size(); index++) {
            entries.recordKind(index);
        }
        for (int index = 0; index < 8; index++) {
            entries.recordLabel("entry" + index);
            entries.recordSet(KindSet.of(ParseKind.KINDS.registry().kind(index),
                    ParseKind.KINDS.registry().kind(index + 1)));
        }

        assertAll(
                () -> assertThat(describe(labels)).isEqualTo(
                        "label0, label1, label2, label3, label4, label5, label6 or label7"),
                () -> assertThat(describe(entries)).contains("or"));
    }

    @Test
    @DisplayName("clear and snapshot restore replace mutable state exactly")
    void clearsAndRestoresSnapshots() {
        final ExpectedSet expected = expectedSet();
        expected.recordKind(TestParsers.kind(ParseKind.IDENT).id());
        expected.recordLabel("expression");
        final ExpectedSet.Snapshot snapshot = expected.snapshot();
        expected.clear();
        expected.recordKind(TestParsers.kind(ParseKind.PLUS).id());
        final String changed = describe(expected);
        expected.restore(snapshot);

        assertAll(
                () -> assertThat(changed).isEqualTo("`+`"),
                () -> assertThat(describe(expected)).isEqualTo("ident or expression"),
                () -> {
                    expected.clear();
                    assertThat(expected.isEmpty()).isTrue();
                });
    }


    @Test
    @DisplayName("display duplicates beyond the first eight do not inflate the omitted count")
    void removesLateDisplayDuplicates() {
        final ExpectedSet expected = expectedSet();
        expected.recordSet(KindSet.of(
                TestParsers.kind(ParseKind.IDENT), TestParsers.kind(ParseKind.NUMBER),
                TestParsers.kind(ParseKind.PLUS), TestParsers.kind(ParseKind.STAR),
                TestParsers.kind(ParseKind.GT), TestParsers.kind(ParseKind.SHIFT_RIGHT),
                TestParsers.kind(ParseKind.L_PAREN), TestParsers.kind(ParseKind.R_PAREN),
                TestParsers.kind(ParseKind.SEMI)));
        expected.recordLabel("`;`");

        assertThat(describe(expected)).isEqualTo(
                "ident, number, `+`, `*`, `>`, `>>`, `(`, `)` or 1 more");
    }

    @Test
    @DisplayName("a kind registered beyond the construction bitset is deduplicated across entries and sets")
    void deduplicatesKindsRegisteredLater() {
        final KindRegistry registry = KindRegistry.create();
        registry.register("test", "BASE", KindSpec.token());
        final ExpectedSet expected = new ExpectedSet(registry.size());
        for (int index = 0; index < 70; index++) {
            registry.register("test", "PADDING_" + index, KindSpec.token());
        }
        final SyntaxKind late = registry.register("test", "LATE", KindSpec.token());
        expected.recordKind(late.id());
        expected.recordSet(KindSet.of(late));

        assertThat(expected.describe(registry, new long[1], new int[1])).isEqualTo("late");
    }

    /**
     * Creates empty state sized to the shared fixture registry.
     *
     * @return a new expected set
     */
    @NotNull
    private static ExpectedSet expectedSet() {
        return new ExpectedSet(ParseKind.KINDS.registry().size());
    }

    /**
     * Renders using right-sized caller scratch arrays.
     *
     * @param expected the state to render
     * @return the rendered expectation description
     */
    @NotNull
    private static String describe(@NotNull final ExpectedSet expected) {
        final KindRegistry registry = ParseKind.KINDS.registry();
        final int words = Math.max(1, (registry.size() + Long.SIZE - 1) / Long.SIZE);
        return expected.describe(registry, new long[words], new int[words]);
    }
}
