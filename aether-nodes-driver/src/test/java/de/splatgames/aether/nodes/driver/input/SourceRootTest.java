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

package de.splatgames.aether.nodes.driver.input;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies source-root validation and defensive glob-list copies.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SourceRootTest {

    @Test
    @DisplayName("construction validates the source root id")
    void validatesId() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new SourceRoot("", Path.of("src"), List.of(), List.of()))
                        .withMessage("source root id \"\" is invalid: expected 1..128 characters"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new SourceRoot("a b", Path.of("src"), List.of(), List.of()))
                        .withMessageContaining("expected only ASCII letters"));
    }

    @Test
    @DisplayName("construction copies include and exclude lists")
    void copiesLists() {
        final Glob glob = Objects.requireNonNull(Glob.compile("**").glob(), "glob");
        final List<Glob> includes = new ArrayList<>(List.of(glob));
        final List<Glob> excludes = new ArrayList<>();
        final SourceRoot root = new SourceRoot("src", Path.of("src"), includes, excludes);
        includes.clear();
        excludes.add(glob);
        assertAll(
                () -> assertThat(root.includes()).containsExactly(glob),
                () -> assertThat(root.excludes()).isEmpty());
    }

    @Test
    @DisplayName("construction rejects null components and elements")
    void rejectsNulls() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new SourceRoot(null, Path.of("src"), List.of(), List.of()))
                        .withMessage("id"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new SourceRoot("src", null, List.of(), List.of()))
                        .withMessage("directory"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new SourceRoot("src", Path.of("src"), null, List.of()))
                        .withMessage("includes"));
    }
}
