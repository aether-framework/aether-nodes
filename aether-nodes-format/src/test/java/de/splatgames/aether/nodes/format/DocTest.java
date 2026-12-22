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

package de.splatgames.aether.nodes.format;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the frozen document records and their iterative value semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DocTest {

    @Test
    @DisplayName("text rejects CR and LF at the first exact index")
    void textRejectsLineTerminators() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Doc.Text("a\nb"))
                        .withMessage("text must not contain a line terminator: index 1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Doc.Text("a\rb"))
                        .withMessage("text must not contain a line terminator: index 1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Doc.Text("\r\n"))
                        .withMessage("text must not contain a line terminator: index 0"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Doc.Text(null))
                        .withMessage("text"));
    }

    @Test
    @DisplayName("concat and fill defensively copy and reject indexed null elements")
    void listRecordsCopyAndValidate() {
        final ArrayList<Doc> mutable = new ArrayList<>(List.of(new Doc.Text("a")));
        final Doc.Concat concat = new Doc.Concat(mutable);
        final Doc.Fill fill = new Doc.Fill(mutable);
        mutable.add(new Doc.Text("b"));

        assertAll(
                () -> assertThat(concat.parts()).containsExactly(new Doc.Text("a")),
                () -> assertThat(fill.parts()).containsExactly(new Doc.Text("a")),
                () -> assertThatThrownBy(() -> concat.parts().add(new Doc.Text("x")))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Doc.Concat(Arrays.asList(new Doc.Text("a"), null)))
                        .withMessage("parts[1] is null"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Doc.Fill(null))
                        .withMessage("parts"));
    }

    @Test
    @Timeout(60)
    @SuppressWarnings("JdkObsolete")
    @DisplayName("concat and fill copy one hundred thousand linked-list parts linearly")
    void listRecordsCopyLinkedListsLinearly() {
        final List<Doc> parts = new LinkedList<>();
        for (int index = 0; index < 100_000; index++) {
            parts.add(Docs.text("x"));
        }

        assertAll(
                () -> assertThat(new Doc.Concat(parts).parts()).hasSize(100_000),
                () -> assertThat(new Doc.Fill(parts).parts()).hasSize(100_000));
    }

    @Test
    @DisplayName("all reference records reject their required components")
    void recordsRejectRequiredNullComponents() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> new Doc.Line(null)).withMessage("kind"),
                () -> assertThatNullPointerException().isThrownBy(() -> new Doc.Group(null, false, null))
                        .withMessage("contents"),
                () -> assertThatNullPointerException().isThrownBy(() -> new Doc.Indent(null)).withMessage("contents"),
                () -> assertThatNullPointerException().isThrownBy(() -> new Doc.Align(1, null))
                        .withMessage("contents"),
                () -> assertThatNullPointerException().isThrownBy(() -> new Doc.IfBreak(null, Docs.empty(), null))
                        .withMessage("breakContents"),
                () -> assertThatNullPointerException().isThrownBy(() -> new Doc.IfBreak(Docs.empty(), null, null))
                        .withMessage("flatContents"),
                () -> assertThatNullPointerException().isThrownBy(() -> new Doc.LineSuffix(null))
                        .withMessage("contents"),
                () -> assertThatNullPointerException().isThrownBy(() -> new Doc.Annotated(null, Docs.empty()))
                        .withMessage("annotation"),
                () -> assertThatNullPointerException().isThrownBy(() -> new Doc.Annotated("x", null))
                        .withMessage("contents"));
    }

    @Test
    @DisplayName("align accepts its limits and rejects values outside them")
    void alignValidatesBounds() {
        assertAll(
                () -> assertThat(new Doc.Align(1, Docs.empty()).spaces()).isEqualTo(1),
                () -> assertThat(new Doc.Align(1_000, Docs.empty()).spaces()).isEqualTo(1_000),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Doc.Align(0, Docs.empty()))
                        .withMessage("spaces must be in [1, 1000]: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Doc.Align(1_001, Docs.empty()))
                        .withMessage("spaces must be in [1, 1000]: 1001"));
    }

    @Test
    @DisplayName("the permitted records and line kinds are the frozen ordered sets")
    void hierarchyIsFrozen() {
        assertAll(
                () -> assertThat(Doc.class.getPermittedSubclasses())
                        .extracting(Class::getSimpleName)
                        .containsExactly("Text", "Line", "Concat", "Group", "Indent", "Align", "IfBreak", "Fill",
                                "LineSuffix", "LineSuffixBoundary", "BreakParent", "Annotated"),
                () -> assertThat(Doc.LineKind.values())
                        .containsExactly(Doc.LineKind.SPACE, Doc.LineKind.SOFT, Doc.LineKind.HARD,
                                Doc.LineKind.LITERAL));
    }

    @Test
    @DisplayName("structural equality uses group identity and deterministic hashes")
    void equalityUsesGroupIdentity() {
        final GroupId firstId = GroupId.create("same");
        final GroupId secondId = GroupId.create("same");
        final GroupId namedId = GroupId.create("different");
        final Doc first = new Doc.Group(new Doc.Text("x"), false, firstId);
        final Doc equal = new Doc.Group(new Doc.Text("x"), false, firstId);
        final Doc distinctId = new Doc.Group(new Doc.Text("x"), false, secondId);
        final Doc distinctName = new Doc.Group(new Doc.Text("x"), false, namedId);
        final Doc breaking = new Doc.Group(Docs.empty(), true, null);
        final Doc flat = new Doc.Group(Docs.empty(), false, null);

        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(first).isNotEqualTo(distinctId),
                () -> assertThat(first.hashCode()).isEqualTo(distinctId.hashCode()),
                () -> assertThat(first).isNotEqualTo(distinctName),
                () -> assertThat(first.hashCode()).isNotEqualTo(distinctName.hashCode()),
                () -> assertThat(breaking).isNotEqualTo(flat),
                () -> assertThat(breaking.hashCode()).isNotEqualTo(flat.hashCode()),
                () -> assertThat(deepIndent(1_000, "a").hashCode())
                        .isNotEqualTo(deepIndent(1_000, "b").hashCode()));
    }

    @Test
    @DisplayName("common list shapes hash apart")
    void commonListShapesHashApart() {
        final HashSet<Integer> hashes = new HashSet<>();
        final ArrayList<Doc> parts = new ArrayList<>();
        for (int count = 1; count <= 100; count++) {
            parts.add(new Doc.Text("x"));
            hashes.add(new Doc.Concat(parts).hashCode());
        }
        assertThat(hashes).hasSize(100);
    }

    @Test
    @DisplayName("string forms are exact bounded and do not split a surrogate pair")
    void stringFormsAreBounded() {
        final String splitBoundary = "a".repeat(31) + "😀z";
        assertAll(
                () -> assertThat(new Doc.Text("a\tb\\c\"").toString())
                        .isEqualTo("Text[\"a\\tb\\\\c\\\"\"]"),
                () -> assertThat(new Doc.Text(splitBoundary).toString())
                        .isEqualTo("Text[\"" + "a".repeat(31) + "...\"]"),
                () -> assertThat(new Doc.Line(Doc.LineKind.SOFT)).hasToString("Line[SOFT]"),
                () -> assertThat(new Doc.Concat(List.of(Docs.empty()))).hasToString("Concat[1 part]"),
                () -> assertThat(new Doc.Concat(List.of())).hasToString("Concat[0 parts]"),
                () -> assertThat(new Doc.Group(Docs.empty(), false, GroupId.create("header")))
                        .hasToString("Group[shouldBreak=false, id=header]"),
                () -> assertThat(new Doc.Indent(Docs.empty())).hasToString("Indent"),
                () -> assertThat(new Doc.Align(2, Docs.empty())).hasToString("Align[2]"),
                () -> assertThat(new Doc.IfBreak(Docs.empty(), Docs.empty(), null))
                        .hasToString("IfBreak[group=null]"),
                () -> assertThat(new Doc.Fill(List.of(Docs.empty(), Docs.line())))
                        .hasToString("Fill[2 parts]"),
                () -> assertThat(new Doc.LineSuffix(Docs.empty())).hasToString("LineSuffix"),
                () -> assertThat(new Doc.LineSuffixBoundary()).hasToString("LineSuffixBoundary"),
                () -> assertThat(new Doc.BreakParent()).hasToString("BreakParent"),
                () -> assertThat(new Doc.Annotated("region", Docs.empty())).hasToString("Annotated[region]"));
    }

    @Test
    @DisplayName("deep equality hashing and string conversion do not use the call stack")
    void deepValueOperationsAreIterative() throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                final Doc first = deepIndent(100_000, "x");
                final Doc second = deepIndent(100_000, "x");
                assertAll(
                        () -> assertThat(first).isEqualTo(second),
                        () -> assertThat(first.hashCode()).isEqualTo(second.hashCode()),
                        () -> assertThat(first).hasToString("Indent"));
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        }, "deep-doc-values", 256L * 1_024L);

        thread.start();
        thread.join(60_000L);

        assertAll(
                () -> assertThat(thread.isAlive()).as("deep operation thread finished").isFalse(),
                () -> assertThat(failure.get()).isNull());
    }

    /**
     * Builds a deeply nested indentation chain iteratively.
     *
     * @param depth the number of indentation records
     * @param text the leaf text
     * @return the nested root
     */
    @NotNull
    private static Doc deepIndent(final int depth, @NotNull final String text) {
        Doc result = new Doc.Text(text);
        for (int index = 0; index < depth; index++) {
            result = new Doc.Indent(result);
        }
        return result;
    }
}
