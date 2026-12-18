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

package de.splatgames.aether.nodes.format;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies group identity creation and inspection.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GroupIdTest {

    @Test
    @DisplayName("creation retains the debug name and each result has distinct identity")
    void creationUsesIdentity() {
        final GroupId first = GroupId.create("header");
        final GroupId second = GroupId.create("header");

        assertAll(
                () -> assertThat(first.debugName()).isEqualTo("header"),
                () -> assertThat(first).isNotSameAs(second),
                () -> assertThat(first).isNotEqualTo(second),
                () -> assertThat(GroupId.create("").debugName()).isEmpty(),
                () -> assertThat(first).hasToString("GroupId[header]"));
    }

    @Test
    @DisplayName("creation rejects a null debug name")
    void creationRejectsNull() {
        assertThatNullPointerException()
                .isThrownBy(() -> GroupId.create(null))
                .withMessage("debugName");
    }
}
