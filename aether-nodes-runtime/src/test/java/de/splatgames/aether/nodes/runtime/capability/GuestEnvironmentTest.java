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

package de.splatgames.aether.nodes.runtime.capability;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Verifies immutable, sorted and secret-free environment snapshots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GuestEnvironmentTest {

    @Test
    @DisplayName("a map environment snapshots names and values before later mutation")
    void snapshotsSourceMap() {
        final Map<String, String> source = new LinkedHashMap<>();
        source.put("B", "two");
        source.put("A", "secret-value");
        final GuestEnvironment environment = GuestEnvironment.of(source);

        source.put("A", "changed");
        source.put("C", "three");

        assertAll(
                () -> assertThat(environment.variable("A")).isEqualTo("secret-value"),
                () -> assertThat(environment.variable("B")).isEqualTo("two"),
                () -> assertThat(environment.variable("C")).isNull(),
                () -> assertThat(environment.toString()).isEqualTo("GuestEnvironment[A, B]")
                        .doesNotContain("secret-value", "two"));
    }

    @Test
    @DisplayName("the environment description lists at most sixteen sorted names and the omitted count")
    void boundsAndSortsDescription() {
        final Map<String, String> variables = new LinkedHashMap<>();
        for (int index = 19; index >= 0; index--) {
            variables.put("n" + (index < 10 ? "0" : "") + index, "value-" + index);
        }

        final GuestEnvironment environment = GuestEnvironment.of(variables);

        assertThat(environment.toString()).isEqualTo("GuestEnvironment[n00, n01, n02, n03, n04, n05, n06, n07, "
                + "n08, n09, n10, n11, n12, n13, n14, n15, ... (4 more)]").doesNotContain("value-");
    }

    @Test
    @DisplayName("a process environment snapshots only explicitly allowed present names")
    void snapshotsAllowedProcessNames() {
        final String path = System.getenv("PATH");
        final String missing = "AETHER_NODES_TEST_VARIABLE_THAT_DOES_NOT_EXIST_7C45A9";
        assumeTrue(path != null, "PATH must be present to exercise process snapshotting");
        assumeTrue(System.getenv(missing) == null, "the test sentinel must be absent");

        final GuestEnvironment environment = GuestEnvironment.fromProcess(Set.of("PATH", missing));

        assertAll(
                () -> assertThat(environment.variable("PATH")).isEqualTo(path),
                () -> assertThat(environment.variable(missing)).isNull(),
                () -> assertThat(environment.variable("HOME")).isNull());
    }

    @Test
    @DisplayName("environment factories reject null containers and elements with stable messages")
    void rejectsNullInput() {
        final Map<String, String> nullKey = new HashMap<>();
        nullKey.put(null, "value");
        final Map<String, String> nullValue = new HashMap<>();
        nullValue.put("SECRET", null);
        final Set<String> nullName = new java.util.HashSet<>();
        nullName.add(null);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> GuestEnvironment.of(null))
                        .withMessage("variables"),
                () -> assertThatNullPointerException().isThrownBy(() -> GuestEnvironment.of(nullKey))
                        .withMessage("variable name"),
                () -> assertThatNullPointerException().isThrownBy(() -> GuestEnvironment.of(nullValue))
                        .withMessage("value of SECRET"),
                () -> assertThatNullPointerException().isThrownBy(() -> GuestEnvironment.fromProcess(null))
                        .withMessage("names"),
                () -> assertThatNullPointerException().isThrownBy(() -> GuestEnvironment.fromProcess(nullName))
                        .withMessage("variable name"));
    }

    @Test
    @DisplayName("standard lookup rejects a null name by parameter name")
    void lookupRejectsNullName() {
        final GuestEnvironment environment = GuestEnvironment.of(Map.of());

        assertThatNullPointerException().isThrownBy(() -> environment.variable(null)).withMessage("name");
    }
}
