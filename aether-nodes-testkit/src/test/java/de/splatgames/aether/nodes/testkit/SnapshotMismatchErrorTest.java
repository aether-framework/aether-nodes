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

package de.splatgames.aether.nodes.testkit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies mismatch payloads, superclass message construction and diff truncation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SnapshotMismatchErrorTest {

    @Test
    @DisplayName("the constructor rejects every null argument by parameter name")
    void rejectsNullArguments() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new SnapshotMismatchError(null, "", "", "loc"))
                        .withMessage("summary"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new SnapshotMismatchError("s", null, "", "loc"))
                        .withMessage("expected"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new SnapshotMismatchError("s", "", null, "loc"))
                        .withMessage("actual"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new SnapshotMismatchError("s", "", "", null))
                        .withMessage("location"));
    }

    @Test
    @DisplayName("a small mismatch exposes verbatim values, location and complete diff")
    void exposesMismatchPayload() {
        final SnapshotMismatchError error = new SnapshotMismatchError("summary", "a\n", "b\n", "file:1");
        final String diff = """
                --- expected
                +++ actual
                @@ -1 +1 @@
                -a
                +b
                """;

        assertAll(
                () -> assertThat(error.expected()).isEqualTo("a\n"),
                () -> assertThat(error.actual()).isEqualTo("b\n"),
                () -> assertThat(error.location()).isEqualTo("file:1"),
                () -> assertThat(error.diff()).isEqualTo(diff),
                () -> assertThat(error.getMessage()).isEqualTo("summary\n" + diff.stripTrailing()),
                () -> assertThat(error.getCause()).isNull());
    }

    @Test
    @DisplayName("an empty diff leaves the inherited message equal to the summary")
    void emptyDiffUsesSummaryOnly() {
        final SnapshotMismatchError error = new SnapshotMismatchError("summary", "same", "same", "loc");

        assertAll(
                () -> assertThat(error.diff()).isEmpty(),
                () -> assertThat(error.getMessage()).isEqualTo("summary"));
    }

    @Test
    @DisplayName("the inherited message keeps one thousand of one thousand five hundred three diff lines")
    void truncatesMessageDiff() {
        final StringBuilder actual = new StringBuilder();
        for (int line = 1; line <= 1_500; line++) {
            actual.append('l').append(line).append('\n');
        }

        final SnapshotMismatchError error = new SnapshotMismatchError("s", "", actual.toString(), "loc");

        assertAll(
                () -> assertThat(lineCount(error.diff())).isEqualTo(1_503),
                () -> assertThat(error.getMessage()).endsWith(
                        "+l997\n... 503 more diff lines; see SnapshotMismatchError.diff()"),
                () -> assertThat(error.getMessage()).doesNotContain("+l998\n"));
    }

    /**
     * Counts newline-terminated diff lines without applying a broader Unicode line grammar.
     *
     * @param text newline-terminated diff text
     * @return number of LF units
     */
    private static int lineCount(@org.jetbrains.annotations.NotNull final String text) {
        int count = 0;
        for (int index = 0; index < text.length(); index++) {
            if (text.charAt(index) == '\n') {
                count++;
            }
        }
        return count;
    }
}
