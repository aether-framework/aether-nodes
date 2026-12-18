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

package de.splatgames.aether.nodes.kit.lines;

import de.splatgames.aether.nodes.kit.lines.shape.EntrySyntax;
import de.splatgames.aether.nodes.kit.lines.shape.LineClassifier;
import de.splatgames.aether.nodes.kit.lines.shape.SectionSyntax;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies automatic indentation-head recognition through the line classifier.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EntryHeadPredicateTest {

    @Test
    @DisplayName("only delimited entries are accepted as indentation heads")
    void acceptsDelimitedEntries() {
        final EntrySyntax entries = EntrySyntax.builder()
                .delimiter("=")
                .bareKeys(EntrySyntax.BareKeys.ALLOW)
                .build();
        final EntryHeadPredicate predicate = new EntryHeadPredicate(
                LineClassifier.of(null, SectionSyntax.brackets(), entries));
        final String text = "  k = v\n[section]\nbare";

        assertAll(
                () -> assertThat(predicate.test(text, 0, 7)).isTrue(),
                () -> assertThat(predicate.test(text, 8, 17)).isFalse(),
                () -> assertThat(predicate.test(text, 18, 22)).isFalse(),
                () -> assertThat(predicate.toString()).isEqualTo("entry head predicate"));
    }

    @Test
    @DisplayName("constructor and delegated range checks reject misuse")
    void rejectsInvalidArguments() {
        final EntryHeadPredicate predicate = new EntryHeadPredicate(
                LineClassifier.of(null, null, EntrySyntax.delimiters("=")));

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new EntryHeadPredicate(null))
                        .withMessage("classifier"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> predicate.test(null, 0, 0))
                        .withMessage("text"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> predicate.test("x", -1, 1)),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> predicate.test("x", 0, 2)));
    }
}
