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

package de.splatgames.aether.nodes.preprocess.pattern;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.preprocess.token.TokenSlice;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;


import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes bounded pattern selection and verifies every successful binding slice.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PatternMacroFuzzTest {

    /**
     * Safe matcher shapes covering exacts, fragments, delimiters, separators, and competing repetitions.
     */
    private static final String @NotNull [] MATCHERS = {
        "$x:tt",
        "$($x:tt),*",
        "$($x:ident)*",
        "($x:tt)",
        "$($a:tt)* $($b:tt)*",
        "$(a)? b"
    };

    /**
     * Input spellings selected by arbitrary bytes.
     */
    private static final String @NotNull [] TOKENS = {"a", "b", ",", "(", ")", "[", "]"};

    @FuzzTest
    @DisplayName("bounded generated inputs produce total results with in-range ordered binding slices")
    void matchesGeneratedInputs(@NotNull final FuzzedDataProvider data) {
        final int matcherIndex = data.remainingBytes() == 0
                ? 0 : data.consumeInt(0, MATCHERS.length - 1);
        final int count = data.remainingBytes() == 0 ? 0 : data.consumeInt(0, 16);
        final StringBuilder source = new StringBuilder();
        for (int index = 0; index < count && data.remainingBytes() > 0; index++) {
            if (source.length() > 0) {
                source.append(' ');
            }
            source.append(TOKENS[data.consumeInt(0, TOKENS.length - 1)]);
        }
        final PatternMacro macro = MiniRules.macro(
                "m", MiniRules.rule(MATCHERS[matcherIndex], ""));
        final TokenBuffer tokens = MiniRules.tokens(source.toString());

        final MatchResult result = macro.match(tokens, 0, tokens.size() - 1);

        assertThat(result).isInstanceOfAny(
                MatchResult.Matched.class,
                MatchResult.NoMatch.class,
                MatchResult.Ambiguous.class,
                MatchResult.TooManyStates.class);
        if (result instanceof final MatchResult.Matched matched) {
            verifyBindings(matched.bindings(), tokens.size() - 1);
        }
    }

    /**
     * Verifies depth-zero and depth-one captures used by the generated matcher family.
     *
     * @param bindings successful bindings
     * @param end exclusive matched input end
     */
    private static void verifyBindings(@NotNull final Bindings bindings, final int end) {
        for (final String name : bindings.names()) {
            final int depth = bindings.depth(name);
            assertThat(depth).isBetween(0, 1);
            if (depth == 0) {
                verifySlice(bindings.get(name), 0, end);
            } else {
                final int count = bindings.count(name);
                int previousEnd = 0;
                for (int iteration = 0; iteration < count; iteration++) {
                    final TokenSlice slice = bindings.get(name, iteration);
                    verifySlice(slice, previousEnd, end);
                    previousEnd = slice.to();
                }
                assertThat(bindings.get(name, count)).isNull();
            }
        }
    }

    /**
     * Verifies one required capture lies in range and does not precede the previous capture.
     *
     * @param slice capture slice
     * @param minimumStart previous exclusive end
     * @param end matched input end
     */
    private static void verifySlice(@NotNull final TokenSlice slice,
            final int minimumStart,
            final int end) {
        assertThat(slice.from()).isBetween(minimumStart, end);
        assertThat(slice.to()).isBetween(slice.from(), end);
    }
}
