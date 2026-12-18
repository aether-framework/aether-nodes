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

import de.splatgames.aether.nodes.source.ResourceId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies directory entry validation and value semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DirectoryEntryTest {

    @Test
    @DisplayName("directory entries expose names, identities and both directory flag values")
    void exposesComponents() {
        final ResourceId id = ResourceId.parse("mem:/a.cfg");
        final DirectoryEntry file = new DirectoryEntry("a.cfg", id, false);
        final DirectoryEntry directory = new DirectoryEntry("sub", ResourceId.parse("mem:/sub"), true);

        assertAll(
                () -> assertThat(file.name()).isEqualTo("a.cfg"),
                () -> assertThat(file.resource()).isSameAs(id),
                () -> assertThat(file.directory()).isFalse(),
                () -> assertThat(directory.directory()).isTrue());
    }

    @Test
    @DisplayName("directory entries reject null, empty and slash-containing names")
    void rejectsInvalidComponents() {
        final ResourceId id = ResourceId.parse("mem:/a");

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new DirectoryEntry(null, id, false))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new DirectoryEntry("a", null, false))
                        .withMessage("resource"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new DirectoryEntry("", id, false))
                        .withMessage("name must not be empty"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new DirectoryEntry("a/b", id, false))
                        .withMessage("name must not contain '/': a/b"));
    }

    @Test
    @DisplayName("directory entry equality includes every component")
    void hasStructuralValueSemantics() {
        final DirectoryEntry first = new DirectoryEntry("a", ResourceId.parse("mem:/a"), false);
        final DirectoryEntry equal = new DirectoryEntry("a", ResourceId.parse("mem:/a"), false);
        final DirectoryEntry different = new DirectoryEntry("a", ResourceId.parse("mem:/a"), true);

        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(first).isNotEqualTo(different));
    }
}
