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

package de.splatgames.aether.nodes.ide.rename;

import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies construction, copies and the redacted summary of a rename refusal.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class RenameRefusalTest {

    /**
     * A place in the first file.
     */
    @NotNull
    private static final FileRange FIRST = new FileRange(new FileId(0), TextRange.of(1, 2));

    /**
     * A place in the second file.
     */
    @NotNull
    private static final FileRange SECOND = new FileRange(new FileId(1), TextRange.of(0, 2));

    @Test
    @DisplayName("places keep the order in which they were added, and adding one leaves the original alone")
    void addsPlaces() {
        final RenameRefusal plain = RenameRefusal.of("taken \uD83D\uDE00");
        final RenameRefusal placed = plain.withPlace(SECOND).withPlace(FIRST).withPlace(SECOND);

        assertThat(plain.reason()).isEqualTo("taken \uD83D\uDE00");
        assertThat(plain.places()).isEmpty();
        assertThat(placed.reason()).isEqualTo("taken \uD83D\uDE00");
        assertThat(placed.places()).containsExactly(SECOND, FIRST, SECOND);
        assertThatThrownBy(() -> placed.places().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "a\nb", "a\rb", "a\u2028b", "a\tb"})
    @DisplayName("a blank reason and one with a line break are rejected without repeating it")
    void rejectsReasons(@NotNull final String reason) {
        assertThatIllegalArgumentException().isThrownBy(() -> RenameRefusal.of(reason))
                .withMessageStartingWith("the reason of a rename refusal is");
    }

    @Test
    @DisplayName("reason, places and their order decide about equality, and refusals of one reason hash apart")
    void comparesValues() {
        final RenameRefusal refusal = RenameRefusal.of("a").withPlace(FIRST).withPlace(SECOND);

        assertThat(refusal).isEqualTo(RenameRefusal.of("a").withPlace(FIRST).withPlace(SECOND))
                .hasSameHashCodeAs(RenameRefusal.of("a").withPlace(FIRST).withPlace(SECOND))
                .isNotEqualTo(RenameRefusal.of("a").withPlace(SECOND).withPlace(FIRST))
                .isNotEqualTo(RenameRefusal.of("b").withPlace(FIRST).withPlace(SECOND))
                .isNotEqualTo(RenameRefusal.of("a"))
                .isNotEqualTo("a");
        final Set<Integer> hashes = new HashSet<>();
        for (int offset = 0; offset < 100; offset++) {
            hashes.add(RenameRefusal.of("a").withPlace(
                    new FileRange(new FileId(0), TextRange.of(offset, offset))).hashCode());
        }
        assertThat(hashes).hasSize(100);
    }

    @Test
    @DisplayName("the summary shows the number of places and neither reason nor file")
    void hidesReason() {
        assertThat(RenameRefusal.of("the name `hunter2` is used").withPlace(FIRST).withPlace(SECOND))
                .hasToString("RenameRefusal[2 places]");
    }

    @Test
    @DisplayName("null arguments are rejected by name")
    void rejectsNull() {
        assertThatNullPointerException().isThrownBy(() -> RenameRefusal.of(null)).withMessage("reason");
        assertThatNullPointerException().isThrownBy(() -> RenameRefusal.of("a").withPlace(null)).withMessage("place");
        assertThatNullPointerException().isThrownBy(() -> RenameResult.of(null)).withMessage("edit");
    }
}
