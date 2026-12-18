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

import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies test-case validation, record equality and bounded rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TestCaseTest {

    /**
     * Stable no-op callback reused to exercise record equality.
     */
    private static final TestBody BODY = () -> {
    };

    @Test
    @DisplayName("a test case rejects null required components")
    void rejectsNullComponents() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new TestCase(null, null, BODY).toString())
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new TestCase("a", null, null).toString())
                        .withMessage("body"));
    }

    @Test
    @DisplayName("a test case rejects a blank display name")
    void rejectsBlankName() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new TestCase(" \t", null, BODY))
                .withMessage("test name must not be blank");
    }

    @Test
    @DisplayName("record equality includes name, source and callback equality")
    void equalityUsesAllComponents() {
        final URI source = URI.create("file:///x");
        final TestCase first = new TestCase("a", source, BODY);
        final TestCase equal = new TestCase("a", source, BODY);
        final TestCase different = new TestCase("a", source, () -> {
        });

        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(first).isNotEqualTo(different));
    }

    @Test
    @DisplayName("toString omits the callback")
    void boundedToString() {
        assertThat(new TestCase("a", null, BODY).toString())
                .isEqualTo("TestCase[name=a, source=null]");
    }
}
