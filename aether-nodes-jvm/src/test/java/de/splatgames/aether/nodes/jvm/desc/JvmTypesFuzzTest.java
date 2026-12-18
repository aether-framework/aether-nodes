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

package de.splatgames.aether.nodes.jvm.desc;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.emit.literal.JavaLiterals;
import org.jetbrains.annotations.NotNull;

import java.lang.constant.ClassDesc;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Exercises the Java type parser over arbitrary decoded input.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JvmTypesFuzzTest {

    @FuzzTest
    void parseIsTotal(@NotNull final byte[] data) {
        final String spelling = new String(data, StandardCharsets.UTF_8);
        try {
            final ClassDesc parsed = JvmTypes.parse(spelling);
            final String descriptor = parsed.descriptorString();
            int rank = 0;
            while (rank < descriptor.length() && descriptor.charAt(rank) == '[') {
                rank++;
            }
            assertThat(rank).isLessThanOrEqualTo(JvmTypes.MAX_ARRAY_DIMENSIONS);
            assertThat(JavaLiterals.modifiedUtf8Length(descriptor)).isLessThanOrEqualTo(65_535);
            assertThat(JvmTypes.parse(toJavaSpelling(descriptor))).isEqualTo(parsed);
        } catch (final IllegalArgumentException ignored) {
            // Rejection is the specified result for malformed input.
        }
    }

    /**
     * Converts one descriptor returned by the parser into the parser's Java spelling.
     *
     * @param descriptor the valid field or void descriptor
     * @return an exact spelling accepted by {@link JvmTypes#parse(String)}
     */
    @NotNull
    private static String toJavaSpelling(@NotNull final String descriptor) {
        int rank = 0;
        while (rank < descriptor.length() && descriptor.charAt(rank) == '[') {
            rank++;
        }
        final String component = switch (descriptor.charAt(rank)) {
            case 'Z' -> "boolean";
            case 'B' -> "byte";
            case 'C' -> "char";
            case 'S' -> "short";
            case 'I' -> "int";
            case 'J' -> "long";
            case 'F' -> "float";
            case 'D' -> "double";
            case 'V' -> "void";
            case 'L' -> descriptor.substring(rank + 1, descriptor.length() - 1).replace('/', '.');
            default -> throw new AssertionError("unexpected descriptor: " + descriptor);
        };
        return component + "[]".repeat(rank);
    }
}
