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

package de.splatgames.aether.nodes.ide.internal;

import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.source.SourceMap;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies generation-local lazy disk input keys.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DiskKeyTest {

    @Test
    @DisplayName("compares environments by identity and files by value")
    void comparesComponents() {
        final HostEnvironment firstEnvironment = InternalTestEnvironment.create(
                new FileRegistry(), SourceMap.create(), 2);
        final HostEnvironment secondEnvironment = InternalTestEnvironment.create(
                new FileRegistry(), SourceMap.create(), 2);
        final DiskKey first = new DiskKey(firstEnvironment, new FileId(7));
        final DiskKey equal = new DiskKey(firstEnvironment, new FileId(7));
        final DiskKey otherEnvironment = new DiskKey(secondEnvironment, new FileId(7));

        assertThat(first).isEqualTo(equal).hasSameHashCodeAs(equal);
        assertThat(first).isNotEqualTo(otherEnvironment);
        assertThat(first.hashCode()).isEqualTo(7);
        assertThat(first.toString()).isEqualTo("DiskKey[generation=2, file=7]");
    }

    @Test
    @DisplayName("rejects null components")
    void rejectsNulls() {
        final HostEnvironment environment = InternalTestEnvironment.create(
                new FileRegistry(), SourceMap.create(), 0);

        assertThatNullPointerException().isThrownBy(() -> new DiskKey(null, new FileId(0)))
                .withMessage("environment");
        assertThatNullPointerException().isThrownBy(() -> new DiskKey(environment, null)).withMessage("file");
    }
}
