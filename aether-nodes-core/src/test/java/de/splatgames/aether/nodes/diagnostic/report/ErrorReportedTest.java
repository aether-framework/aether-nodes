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

package de.splatgames.aether.nodes.diagnostic.report;

import java.lang.reflect.Constructor;
import java.lang.reflect.Modifier;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies proof construction visibility, type equality and stable debugging forms.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ErrorReportedTest {

    @Test
    @DisplayName("proofs from different collectors compare equal with one stable hash")
    void usesTypeEquality() {
        final ErrorReported first = Diagnostics.create().error("first");
        final ErrorReported second = Diagnostics.create().error("second");
        final Set<ErrorReported> proofs = new HashSet<>();
        proofs.add(first);
        proofs.add(second);

        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first.hashCode()).isEqualTo(1_163_022_927),
                () -> assertThat(second.hashCode()).isEqualTo(1_163_022_927),
                () -> assertThat(first.toString()).isEqualTo("ErrorReported"),
                () -> assertThat(proofs).hasSize(1),
                () -> assertThat(first).isNotEqualTo(null).isNotEqualTo("ErrorReported"));
    }

    @Test
    @DisplayName("every declared constructor is private")
    void keepsConstructionPrivate() {
        final Constructor<?>[] constructors = ErrorReported.class.getDeclaredConstructors();

        assertThat(constructors).isNotEmpty().allMatch(constructor -> Modifier.isPrivate(constructor.getModifiers()));
    }
}
