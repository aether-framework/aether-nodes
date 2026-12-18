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

package de.splatgames.aether.nodes.process.exec;

import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes both argument-file writers against independent target-tokenizer ports.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ArgumentFilesFuzzTest {

    @FuzzTest
    void roundTripsThroughReferenceTokenizers(@NotNull final byte @NotNull [] input) {
        final String decoded = new String(input, StandardCharsets.UTF_8);
        final List<String> javaArguments = splitAtNul(decoded);
        final List<String> gnuArguments = javaArguments.stream()
                .filter(argument -> !argument.isEmpty() && argument.charAt(0) != '@')
                .toList();
        final String gnu = ArgumentFiles.gnuResponseFile(gnuArguments);
        final String java = ArgumentFiles.javaArgumentFile(javaArguments);
        assertAll(
                () -> assertThat(ReferenceTokenizers.llvmGnu(gnu)).isEqualTo(gnuArguments),
                () -> assertThat(ReferenceTokenizers.libibertyGcc12(gnu)).isEqualTo(gnuArguments),
                () -> assertThat(ReferenceTokenizers.libibertyCurrent(gnu)).isEqualTo(gnuArguments),
                () -> assertThat(ReferenceTokenizers.javaLauncher(java)).isEqualTo(javaArguments));
    }

    /**
     * Splits decoded text at NUL while preserving empty positions.
     *
     * @param text decoded text
     * @return immutable NUL-free argument list
     */
    @NotNull
    private static List<String> splitAtNul(@NotNull final String text) {
        final List<String> result = new ArrayList<>();
        int start = 0;
        for (int index = 0; index < text.length(); index++) {
            if (text.charAt(index) == '\0') {
                result.add(text.substring(start, index));
                start = index + 1;
            }
        }
        result.add(text.substring(start));
        return List.copyOf(result);
    }
}
