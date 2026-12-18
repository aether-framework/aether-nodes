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

import de.splatgames.aether.nodes.driver.build.InterfaceCodec;
import de.splatgames.aether.nodes.driver.build.InterfaceFormatException;
import de.splatgames.aether.nodes.driver.build.InterfaceReader;
import de.splatgames.aether.nodes.driver.build.InterfaceWriter;
import de.splatgames.aether.nodes.driver.input.UnitId;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies member-interface headers and multi-member group containers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class InterfaceBlobsTest {

    @Test
    @DisplayName("encodes a versioned member and exposes the decoded value")
    void encodesAndDecodesMember() {
        final TextCodec codec = new TextCodec(7);
        final InterfaceBlobs.EncodedMember<String> encoded = InterfaceBlobs.encode("api", codec);

        assertAll(
                () -> assertThat(encoded.blob()).startsWith(0x41, 0x4e, 0x49, 0x46, 0x01, 0x07),
                () -> assertThat(encoded.value()).isEqualTo("decoded:api"),
                () -> assertThat(InterfaceBlobs.decode(encoded.blob(), codec)).isEqualTo("decoded:api"),
                () -> assertThatExceptionOfType(InterfaceFormatException.class)
                        .isThrownBy(() -> InterfaceBlobs.decode(encoded.blob(), new TextCodec(8)))
                        .withMessage("interface codec version 7 does not match 8"));
    }

    @Test
    @DisplayName("round-trips present and absent group members with defensive copies")
    void roundTripsGroup() {
        final List<UnitId> group = List.of(new UnitId("r", "a"), new UnitId("r", "b"));
        final byte[] member = {1, 2, 3};
        final List<byte[]> members = new ArrayList<>();
        members.add(member);
        members.add(null);
        final byte[] blob = InterfaceBlobs.group(group, members);
        member[0] = 9;
        final List<byte[]> decoded = InterfaceBlobs.ungroup(blob, group);

        assertAll(
                () -> assertThat(decoded.getFirst()).containsExactly(1, 2, 3),
                () -> assertThat(decoded.getLast()).isNull(),
                () -> assertThatExceptionOfType(InterfaceFormatException.class)
                        .isThrownBy(() -> InterfaceBlobs.ungroup(
                                blob, List.of(new UnitId("r", "a"), new UnitId("r", "c"))))
                        .withMessage("group member 1 is r:b, expected r:c"));
    }

    /**
     * String codec that changes the decoded representation to prove immediate decoding.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TextCodec implements InterfaceCodec<String> {

        /**
         * Wire format version.
         */
        private final int version;

        /**
         * Creates one codec version.
         *
         * @param version positive wire version
         */
        private TextCodec(final int version) {
            this.version = version;
        }

        /**
         * Writes one string value.
         *
         * @param value interface text
         * @param out binary writer
         */
        @Override
        public void write(@NotNull final String value, @NotNull final InterfaceWriter out) {
            out.writeString(value.startsWith("decoded:") ? value.substring(8) : value);
        }

        /**
         * Reads and decorates one string value.
         *
         * @param in binary reader
         * @return decorated text
         */
        @NotNull
        @Override
        public String read(@NotNull final InterfaceReader in) {
            return "decoded:" + in.readString();
        }

        /**
         * Returns the configured format version.
         *
         * @return positive format version
         */
        @Override
        public int formatVersion() {
            return this.version;
        }
    }
}
