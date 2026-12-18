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

import de.splatgames.aether.nodes.driver.build.InterfaceFormatException;
import de.splatgames.aether.nodes.driver.build.InterfaceReader;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies defensive tagged interface-value decoding and canonical-format rejection.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BinaryInterfaceReaderTest {

    @Test
    @DisplayName("round-trips every writer value and closes after complete consumption")
    void roundTripsValues() {
        final BinaryInterfaceWriter writer = new BinaryInterfaceWriter();
        writer.writeInt(Long.MIN_VALUE);
        writer.writeString("text");
        writer.writeBoolean(false);
        writer.writeBytes(new byte[]{1, 2, 3});
        writer.beginField("items");
        writer.writeSequence(List.of("a", "b"), (out, value) -> out.writeString(value));
        final BinaryInterfaceReader reader = new BinaryInterfaceReader(writer.finish());

        assertAll(
                () -> assertThat(reader.readInt()).isEqualTo(Long.MIN_VALUE),
                () -> assertThat(reader.readString()).isEqualTo("text"),
                () -> assertThat(reader.readBoolean()).isFalse(),
                () -> assertThat(reader.readBytes()).containsExactly(1, 2, 3),
                () -> reader.expectField("items"),
                () -> assertThat(reader.readSequence(input -> input.readString()))
                        .containsExactly("a", "b"));
        reader.finish();
        assertThatIllegalStateException()
                .isThrownBy(reader::readInt)
                .withMessage("interface reader is closed");
    }

    @Test
    @DisplayName("rejects wrong tags, malformed values, non-canonical varints, and trailing bytes")
    void rejectsMalformedStreams() {
        assertAll(
                () -> assertThatExceptionOfType(InterfaceFormatException.class)
                        .isThrownBy(() -> new BinaryInterfaceReader(new byte[]{0x03, 0x02}).readBoolean())
                        .withMessage("invalid boolean 0x02 at byte 1"),
                () -> assertThatExceptionOfType(InterfaceFormatException.class)
                        .isThrownBy(() -> new BinaryInterfaceReader(
                                new byte[]{0x02, 0x02, (byte) 0xc3, 0x28}).readString())
                        .withMessage("malformed UTF-8 string at byte 2"),
                () -> assertThatExceptionOfType(InterfaceFormatException.class)
                        .isThrownBy(() -> new BinaryInterfaceReader(
                                new byte[]{0x04, (byte) 0x80, 0x00}).readBytes())
                        .withMessage("non-canonical length at byte 1"),
                () -> assertThatExceptionOfType(InterfaceFormatException.class)
                        .isThrownBy(() -> {
                            final BinaryInterfaceReader reader = new BinaryInterfaceReader(
                                    new byte[]{0x03, 0x00, 0x01});
                            reader.readBoolean();
                            reader.finish();
                        })
                        .withMessage("trailing bytes at 2"));
    }

    @Test
    @DisplayName("returns owned bytes and immutable non-null sequence values")
    void ownsDecodedValues() {
        final BinaryInterfaceReader bytesReader = new BinaryInterfaceReader(new byte[]{0x04, 0x01, 0x11});
        final byte[] first = bytesReader.readBytes();
        first[0] = 0x22;

        assertAll(
                () -> assertThat(first).containsExactly(0x22),
                () -> assertThatExceptionOfType(InterfaceFormatException.class)
                        .isThrownBy(() -> new BinaryInterfaceReader(new byte[]{0x06, 0x01})
                                .readSequence(_ -> null))
                        .withMessageContaining("sequence element 0 is null"));
    }

    @Test
    @DisplayName("rejects nested hostile sequence counts without allocating from the count")
    void boundsSequenceInitialCapacityByRemainingBytes() {
        final byte[] hostile = new byte[40];
        for (int offset = 0; offset < hostile.length; offset += 5) {
            hostile[offset] = 0x06;
            hostile[offset + 1] = (byte) 0x80;
            hostile[offset + 2] = (byte) 0x80;
            hostile[offset + 3] = (byte) 0x80;
            hostile[offset + 4] = 0x08;
        }
        final BinaryInterfaceReader reader = new BinaryInterfaceReader(hostile);

        assertThatExceptionOfType(InterfaceFormatException.class)
                .isThrownBy(() -> readNestedSequence(reader))
                .withMessageContaining("expected tag");
    }

    /**
     * Reads a recursively nested sequence until the hostile stream ends.
     *
     * @param reader active nested value reader
     * @return non-null marker after a complete sequence
     */
    @NotNull
    private static String readNestedSequence(@NotNull final InterfaceReader reader) {
        reader.readSequence(BinaryInterfaceReaderTest::readNestedSequence);
        return "nested";
    }
}
