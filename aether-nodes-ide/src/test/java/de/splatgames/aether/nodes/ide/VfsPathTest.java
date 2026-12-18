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

package de.splatgames.aether.nodes.ide;

import de.splatgames.aether.nodes.source.ResourceId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies canonical virtual-file path values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class VfsPathTest {

    @Test
    @DisplayName("rejects missing, malformed and line-breaking path spellings")
    void rejectsInvalidSpellings() {
        assertThatNullPointerException().isThrownBy(() -> VfsPath.of((String) null)).withMessage("value");
        assertThatIllegalArgumentException().isThrownBy(() -> VfsPath.of(""))
                .withMessage("a VFS path must not be empty");
        assertThatIllegalArgumentException().isThrownBy(() -> VfsPath.of("a\nb")).withMessageContaining("index 1");
        assertThatIllegalArgumentException().isThrownBy(() -> VfsPath.of("a\rb")).withMessageContaining("index 1");
        assertThatIllegalArgumentException().isThrownBy(() -> VfsPath.of("Mem:///x"))
                .withMessageContaining("invalid VFS path");
        assertThatIllegalArgumentException().isThrownBy(() -> VfsPath.of("no-scheme"))
                .withMessageContaining("invalid VFS path");
    }

    @Test
    @DisplayName("round-trips resource identities and keeps verbatim ordering")
    void roundTripsResources() {
        final ResourceId resource = ResourceId.parse("mem:///b");
        final VfsPath path = VfsPath.of(resource);

        assertThat(path.resource()).isEqualTo(resource);
        assertThat(path.toString()).isEqualTo("mem:///b");
        assertThat(path.compareTo(VfsPath.of("mem:///c"))).isNegative();
        assertThat(VfsPath.of("mem:").fileName()).isEmpty();
    }

    @Test
    @DisplayName("extracts literal file names and extensions")
    void extractsParts() {
        assertThat(VfsPath.of("mem:///dir/a.conf").fileName()).isEqualTo("a.conf");
        assertThat(VfsPath.of("file:///w/").fileName()).isEmpty();
        assertThat(VfsPath.of("untitled:Untitled-1").fileName()).isEqualTo("Untitled-1");
        assertThat(VfsPath.of("mem:///a.tar.gz").extension()).isEqualTo("gz");
        assertThat(VfsPath.of("mem:///.bashrc").extension()).isEmpty();
        assertThat(VfsPath.of("mem:///a.").extension()).isEmpty();
        assertThat(VfsPath.of("mem:///a").extension()).isEmpty();
    }
}
