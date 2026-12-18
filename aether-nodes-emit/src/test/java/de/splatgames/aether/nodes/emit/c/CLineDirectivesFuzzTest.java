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

package de.splatgames.aether.nodes.emit.c;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.emit.internal.StrictUtf8;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Fuzzes C line-directive names against the independent string decoder.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CLineDirectivesFuzzTest {

    @FuzzTest
    @DisplayName("line directive names decode to strict UTF-8 for every valid input")
    void directiveDecodes(@NotNull final FuzzedDataProvider data) {
        final int line = Math.max(1, data.consumeInt() & Integer.MAX_VALUE);
        final String name = data.consumeRemainingAsString();
        if (StrictUtf8.firstLoneSurrogate(name) >= 0) {
            try {
                CLineDirectives.directive(line, name);
                throw new AssertionError("a lone surrogate was accepted");
            } catch (final IllegalArgumentException expected) {
                return;
            }
        }

        final String directive = CLineDirectives.directive(line, name);
        final String prefix = "#line " + line + " ";
        if (!directive.startsWith(prefix)) {
            throw new AssertionError("line directive has the wrong numeric prefix");
        }
        final byte[] decoded = CStringDecoder.decode(directive.substring(prefix.length()));
        final byte[] expected = name.getBytes(StandardCharsets.UTF_8);
        if (!Arrays.equals(decoded, expected)) {
            throw new AssertionError("line directive name did not decode to its UTF-8 bytes");
        }
        if (directive.chars().anyMatch(character -> character > 0x7F)) {
            throw new AssertionError("line directive is not ASCII-only");
        }
    }
}
