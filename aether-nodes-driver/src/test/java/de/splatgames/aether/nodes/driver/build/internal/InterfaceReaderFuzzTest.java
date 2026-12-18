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

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.driver.build.InterfaceFormatException;
import org.jetbrains.annotations.NotNull;

/**
 * Fuzzes every tagged interface-reader entry point with arbitrary finite byte streams.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class InterfaceReaderFuzzTest {

    /**
     * Maximum recursive sequence shape exercised by the test decoder.
     */
    private static final int MAX_FUZZ_NESTING = 128;

    @FuzzTest
    void decode(@NotNull final byte @NotNull [] data) {
        final BinaryInterfaceReader reader = new BinaryInterfaceReader(data);
        try {
            while (reader.peekTag() >= 0) {
                decodeValue(reader, 0);
            }
            reader.finish();
        } catch (final InterfaceFormatException _) {
            // Malformed and non-canonical streams are the specified negative result.
        }
    }

    /**
     * Dispatches one value through the reader's next tag, including mixed and nested sequences.
     *
     * @param reader value reader
     * @param nesting current sequence nesting depth
     * @return non-null marker for a successfully consumed value
     * @throws InterfaceFormatException if the stream has an unknown tag or exceeds the test's nesting bound
     */
    @NotNull
    private static Object decodeValue(@NotNull final BinaryInterfaceReader reader, final int nesting) {
        if (nesting >= MAX_FUZZ_NESTING) {
            throw new InterfaceFormatException("fuzz nesting exceeds " + MAX_FUZZ_NESTING);
        }
        return switch (reader.peekTag()) {
            case 0x01 -> {
                reader.readInt();
                yield Boolean.TRUE;
            }
            case 0x02 -> {
                reader.readString();
                yield Boolean.TRUE;
            }
            case 0x03 -> {
                reader.readBoolean();
                yield Boolean.TRUE;
            }
            case 0x04 -> {
                reader.readBytes();
                yield Boolean.TRUE;
            }
            case 0x05 -> {
                reader.expectField("field");
                yield Boolean.TRUE;
            }
            case 0x06 -> {
                reader.readSequence(input -> decodeValue((BinaryInterfaceReader) input, nesting + 1));
                yield Boolean.TRUE;
            }
            default -> reader.readInt();
        };
    }
}
