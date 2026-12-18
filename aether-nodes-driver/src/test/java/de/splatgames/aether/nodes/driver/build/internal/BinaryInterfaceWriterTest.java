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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies tagged interface-value encoding, export fingerprints, and collection-order enforcement.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BinaryInterfaceWriterTest {

    @Test
    @DisplayName("encodes every value kind with canonical tags and varints")
    void encodesValues() {
        final BinaryInterfaceWriter writer = new BinaryInterfaceWriter();
        writer.writeInt(-1L);
        writer.writeString("é");
        writer.writeBoolean(true);
        writer.writeBytes(new byte[]{0x11, 0x22});
        writer.beginField("x");
        writer.writeSequence(List.of(1L, 2L), (out, value) -> out.writeInt(value));

        assertThat(writer.finish()).containsExactly(
                0x01, 0x01,
                0x02, 0x02, 0xc3, 0xa9,
                0x03, 0x01,
                0x04, 0x02, 0x11, 0x22,
                0x05, 0x01, 0x78,
                0x06, 0x02, 0x01, 0x02, 0x01, 0x04);
    }

    @Test
    @DisplayName("records export bytes and rejects invalid export lifecycles")
    void recordsExports() {
        final BinaryInterfaceWriter writer = new BinaryInterfaceWriter();
        writer.beginExport("api");
        writer.writeInt(7L);
        writer.endExport();
        final byte[] bytes = writer.finish();

        assertAll(
                () -> assertThat(writer.exports()).containsEntry("api", Digest.of(bytes)),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> writer.writeInt(1L))
                        .withMessage("interface writer is closed"));

        final BinaryInterfaceWriter open = new BinaryInterfaceWriter();
        open.beginExport("api");
        assertAll(
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> open.beginExport("nested"))
                        .withMessage("export api is already open"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(open::finish)
                        .withMessage("export api is still open"));
    }

    @Test
    @DisplayName("rejects collections without a guaranteed iteration order and names the last field")
    void rejectsUnorderedCollections() {
        final BinaryInterfaceWriter writer = new BinaryInterfaceWriter();
        writer.beginField("members");

        assertThatIllegalArgumentException()
                .isThrownBy(() -> writer.writeSequence(Set.<String>of(), (out, value) -> out.writeString(value)))
                .withMessageContaining("unordered collection")
                .withMessageContaining("at field members");
    }
}
