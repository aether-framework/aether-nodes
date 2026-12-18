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

package de.splatgames.aether.nodes.analysis.unify;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bidirectional expectation factories and exhaustive routing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExpectationTest {

    @Test
    @DisplayName("inference markers compare equal while check mode carries its expected type")
    void createsExpectationValues() {
        final Expectation<String> firstInfer = Expectation.infer();
        final Expectation<String> secondInfer = Expectation.infer();
        final Expectation<String> check = Expectation.check("Int");

        assertAll(
                () -> assertThat(firstInfer).isEqualTo(secondInfer).isNotSameAs(secondInfer),
                () -> assertThat(check).isEqualTo(new Expectation.Check<>("Int")),
                () -> assertThat(route(firstInfer)).isEqualTo("infer"),
                () -> assertThat(route(check)).isEqualTo("check Int"));
    }

    @Test
    @DisplayName("check mode rejects a missing expected type through both construction paths")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullExpectedType() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> Expectation.check(null))
                        .withMessage("expected"),
                () -> assertThatNullPointerException().isThrownBy(() -> new Expectation.Check<>(null))
                        .withMessage("expected"));
    }

    /**
     * Exhaustively routes both frozen variants.
     *
     * @param expectation the expectation to route
     * @return a literal branch marker
     */
    @NotNull
    private static String route(@NotNull final Expectation<String> expectation) {
        return switch (expectation) {
            case Expectation.Infer<String> ignored -> "infer";
            case Expectation.Check<String>(final String expected) -> "check " + expected;
        };
    }
}
