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

package de.splatgames.aether.nodes.kit.jvmsig.oracle;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies authoritative fixed class-information lookup.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FixedOracleTest {

    @Test
    @DisplayName("stored entries are returned unchanged and other names are absent")
    void returnsStoredEntriesAndAbsentMisses() {
        final ClassInfo stored = ClassInfo.present("sample/Present", ClassKind.CLASS).build();
        final ClassOracle oracle = ClassOracle.of(List.of(stored));

        assertAll(
                () -> assertThat(oracle.lookup("sample/Present")).isSameAs(stored),
                () -> assertThat(oracle.lookup("sample/Missing"))
                        .isEqualTo(ClassInfo.absent("sample/Missing")),
                () -> assertThat(oracle).hasToString("ClassOracle.of(1 classes)"));
    }

    @Test
    @DisplayName("an empty fixed world reports every valid class absent")
    void emptyCollectionIsAuthoritative() {
        assertThat(ClassOracle.of(List.of()).lookup("sample/Missing").status())
                .isEqualTo(LookupStatus.ABSENT);
    }

    @Test
    @DisplayName("stored unknown information is returned rather than changed to absent")
    void preservesStoredStatus() {
        final ClassInfo unknown = ClassInfo.unknown("sample/Maybe");
        assertThat(ClassOracle.of(List.of(unknown)).lookup("sample/Maybe")).isSameAs(unknown);
    }

    @Test
    @DisplayName("the input collection is copied before later caller mutation")
    void copiesInputCollection() {
        final List<ClassInfo> input = new ArrayList<>();
        input.add(ClassInfo.absent("sample/One"));
        final ClassOracle oracle = ClassOracle.of(input);
        input.clear();
        input.add(ClassInfo.unknown("sample/Two"));

        assertAll(
                () -> assertThat(oracle.lookup("sample/One").status()).isEqualTo(LookupStatus.ABSENT),
                () -> assertThat(oracle.lookup("sample/Two").status()).isEqualTo(LookupStatus.ABSENT));
    }

    @Test
    @DisplayName("duplicate names are rejected independently of encounter order")
    void rejectsDuplicateNamesInBothOrders() {
        final ClassInfo absent = ClassInfo.absent("sample/Duplicate");
        final ClassInfo unknown = ClassInfo.unknown("sample/Duplicate");

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ClassOracle.of(List.of(absent, unknown)))
                        .withMessage("duplicate class information for sample/Duplicate"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ClassOracle.of(List.of(unknown, absent)))
                        .withMessage("duplicate class information for sample/Duplicate"));
    }

    @Test
    @DisplayName("null collections and elements are rejected")
    void rejectsNullInput() {
        final List<ClassInfo> withNull = new ArrayList<>();
        withNull.add(null);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ClassOracle.of(null))
                        .withMessage("classes"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ClassOracle.of(withNull))
                        .withMessage("class information"));
    }
}
