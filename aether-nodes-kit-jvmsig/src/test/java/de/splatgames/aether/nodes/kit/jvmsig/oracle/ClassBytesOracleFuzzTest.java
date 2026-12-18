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

package de.splatgames.aether.nodes.kit.jvmsig.oracle;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes malformed and mutated class files against the no-throw lookup contract.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ClassBytesOracleFuzzTest {

    /**
     * Characters used to construct valid internal-name segments.
     */
    private static final String NAME_UNITS = "abcXYZ012_$Ä";

    @FuzzTest
    void bytesNeverThrow(@NotNull final FuzzedDataProvider data) {
        final byte[] bytes = data.consumeRemainingAsBytes();
        final String internalName = validInternalName(bytes);
        final ClassInfo answer = ClassOracle.fromClassBytes(name -> bytes).lookup(internalName);

        assertAll(
                () -> assertThat(answer).isNotNull(),
                () -> assertThat(answer.internalName()).isEqualTo(internalName),
                () -> assertThat(answer.status()).isIn(
                        LookupStatus.PRESENT, LookupStatus.ABSENT, LookupStatus.UNKNOWN));
    }

    @FuzzTest
    void attributeTablesNeverThrow(@NotNull final FuzzedDataProvider data) {
        final byte[] bytes = data.consumeRemainingAsBytes();
        final String internalName = "sample/Bad";
        final ClassInfo answer = ClassOracle.fromClassBytes(name -> bytes).lookup(internalName);

        assertAll(
                () -> assertThat(answer).isNotNull(),
                () -> assertThat(answer.internalName()).isEqualTo(internalName),
                () -> assertThat(answer.status()).isIn(
                        LookupStatus.PRESENT, LookupStatus.ABSENT, LookupStatus.UNKNOWN));
    }

    @FuzzTest
    void classFilesNeverThrow(@NotNull final FuzzedDataProvider data) {
        final String internalName = OracleFixtures.internalName(OracleFixtures.GenericStaticNested.class);
        final byte[] bytes = OracleFixtures.classBytes(internalName);
        final int flips = data.consumeInt(0, Math.min(64, data.remainingBytes()));
        for (int index = 0; index < flips; index++) {
            final int offset = data.consumeInt(0, bytes.length - 1);
            bytes[offset] ^= data.consumeByte();
        }
        final ClassInfo answer = ClassOracle.fromClassBytes(name -> bytes).lookup(internalName);

        assertAll(
                () -> assertThat(answer).isNotNull(),
                () -> assertThat(answer.internalName()).isEqualTo(internalName),
                () -> assertThat(answer.status()).isIn(
                        LookupStatus.PRESENT, LookupStatus.ABSENT, LookupStatus.UNKNOWN));
    }

    /**
     * Builds a non-empty, slash-separated internal name from a deliberately small alphabet.
     *
     * @param bytes the complete fuzz input, also passed unchanged to the class-file parser
     * @return a valid internal name
     */
    @NotNull
    private static String validInternalName(@NotNull final byte[] bytes) {
        final int segmentCount = 1 + unit(bytes, 0) % 4;
        final StringBuilder result = new StringBuilder();
        for (int segment = 0; segment < segmentCount; segment++) {
            if (segment > 0) {
                result.append('/');
            }
            final int length = 1 + unit(bytes, 1 + segment) % 12;
            for (int index = 0; index < length; index++) {
                final int sourceIndex = 5 + segment * 12 + index;
                result.append(NAME_UNITS.charAt(unit(bytes, sourceIndex) % NAME_UNITS.length()));
            }
        }
        return result.toString();
    }

    /**
     * Returns one unsigned fuzz byte with deterministic wraparound for short inputs.
     *
     * @param bytes the complete fuzz input
     * @param index the logical input position
     * @return an unsigned unit from 0 through 255, or zero for empty input
     */
    private static int unit(@NotNull final byte[] bytes, final int index) {
        if (bytes.length == 0) {
            return 0;
        }
        return Byte.toUnsignedInt(bytes[index % bytes.length]);
    }
}
