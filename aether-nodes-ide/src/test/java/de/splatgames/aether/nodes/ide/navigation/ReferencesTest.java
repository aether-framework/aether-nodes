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

package de.splatgames.aether.nodes.ide.navigation;

import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies the places of a references answer and their notice.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ReferencesTest {

    /**
     * One place.
     */
    @NotNull
    private static final FileRange PLACE = new FileRange(new FileId(0), TextRange.of(0, 1));

    @Test
    @DisplayName("an answer copies its places and has no notice until one is added, which leaves the original alone")
    void addsNotice() {
        final List<FileRange> places = new ArrayList<>(List.of(PLACE));
        final References plain = References.of(places);
        places.clear();
        final References noted = plain.withNotice("look at the code");

        assertThat(plain.places()).containsExactly(PLACE);
        assertThat(plain.notice()).isNull();
        assertThat(noted.notice()).isEqualTo("look at the code");
        assertThat(noted.places()).containsExactly(PLACE);
        assertThat(noted.withNotice("other").notice()).isEqualTo("other");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "a\nb", "a\rb", "a\u2028b", "a\tb"})
    @DisplayName("a blank notice and one with a line break are rejected without repeating it")
    void rejectsNotices(@NotNull final String notice) {
        assertThatIllegalArgumentException().isThrownBy(() -> References.of(List.of()).withNotice(notice))
                .withMessageStartingWith("the notice of references is");
    }

    @Test
    @DisplayName("places and notice decide about equality, and the summary keeps the notice to itself")
    void comparesValues() {
        final References noted = References.of(List.of(PLACE)).withNotice("`hunter2` stays");
        final List<FileRange> withNull = new ArrayList<>();
        withNull.add(null);

        assertThat(noted).isEqualTo(References.of(List.of(PLACE)).withNotice("`hunter2` stays"))
                .hasSameHashCodeAs(References.of(List.of(PLACE)).withNotice("`hunter2` stays"))
                .hasToString("References[1 places, notice=true]")
                .isNotEqualTo(References.of(List.of(PLACE)))
                .isNotEqualTo(References.of(List.of()).withNotice("`hunter2` stays"))
                .isNotEqualTo("a");
        assertThatNullPointerException().isThrownBy(() -> References.of(null)).withMessage("places");
        assertThatNullPointerException().isThrownBy(() -> References.of(withNull));
        assertThatNullPointerException().isThrownBy(() -> noted.withNotice(null)).withMessage("text");
    }
}
