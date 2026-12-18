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

package de.splatgames.aether.nodes.driver.build.internal;

import de.splatgames.aether.nodes.driver.cache.Digest;
import de.splatgames.aether.nodes.driver.cache.KeyWriter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies compiler key salt defaults and immutable material descriptions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class KeySaltTest {

    @Test
    @DisplayName("the convenience factory uses the empty key-material domain")
    void createsEmptyMaterial() {
        final Digest implementation = Digest.of(new byte[]{1, 2, 3});
        final KeyWriter writer = KeyWriter.start("aether-nodes/key-material/v1");
        final Digest expected = writer.finish().digest();
        final KeySalt salt = KeySalt.of("framework", "language", "1", implementation);

        assertAll(
                () -> assertThat(salt.material()).isEqualTo(expected),
                () -> assertThat(salt.materialDescription()).containsExactly(
                        "domain = \"aether-nodes/key-material/v1\""),
                () -> assertThat(salt.implementation()).isSameAs(implementation));
    }

    @Test
    @DisplayName("the canonical constructor snapshots descriptions and rejects empty identities")
    void validatesAndCopies() {
        final List<String> description = new ArrayList<>(List.of("line"));
        final Digest digest = Digest.of(new byte[]{1});
        final KeySalt salt = new KeySalt("f", "l", "v", digest, digest, description);
        description.clear();

        assertAll(
                () -> assertThat(salt.materialDescription()).containsExactly("line"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> KeySalt.of("", "l", "v", digest))
                        .withMessage("framework must not be empty"));
    }
}
