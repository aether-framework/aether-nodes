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

package de.splatgames.aether.nodes.source.resource;

import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies environment values, empty-string presence and frozen exhaustiveness.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EnvironmentValueTest {

    @Test
    @DisplayName("an empty environment value remains present")
    void emptyValueIsPresent() {
        final EnvironmentValue.Present present = new EnvironmentValue.Present("");

        assertThat(present.value()).isEmpty();
    }

    @Test
    @DisplayName("all absent environment values compare structurally equal")
    void absentValuesAreEqual() {
        final EnvironmentValue.Absent first = new EnvironmentValue.Absent();
        final EnvironmentValue.Absent second = new EnvironmentValue.Absent();

        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first.hashCode()).isEqualTo(second.hashCode()));
    }

    @Test
    @DisplayName("present and denied variants reject null components")
    void variantsRejectNullComponents() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new EnvironmentValue.Present(null))
                        .withMessage("value"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new EnvironmentValue.Denied(null))
                        .withMessage("reason"));
    }

    @Test
    @DisplayName("the environment hierarchy has exactly three exhaustive variants")
    void permittedSetIsFrozenAndExhaustive() {
        final List<EnvironmentValue> variants = List.of(
                new EnvironmentValue.Present("x"),
                new EnvironmentValue.Absent(),
                new EnvironmentValue.Denied("denied"));

        assertAll(
                () -> assertThat(variants).extracting(EnvironmentValueTest::category)
                        .containsExactly("present", "absent", "denied"),
                () -> assertThat(EnvironmentValue.class.getPermittedSubclasses()).containsExactlyInAnyOrder(
                        EnvironmentValue.Present.class,
                        EnvironmentValue.Absent.class,
                        EnvironmentValue.Denied.class));
    }

    /**
     * Exercises the frozen exhaustive pattern switch.
     *
     * @param value the environment result to classify
     * @return the selected variant label
     */
    @NotNull
    private static String category(@NotNull final EnvironmentValue value) {
        return switch (value) {
            case EnvironmentValue.Present _ -> "present";
            case EnvironmentValue.Absent _ -> "absent";
            case EnvironmentValue.Denied _ -> "denied";
        };
    }
}
