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

package de.splatgames.aether.nodes.preprocess.directive.internal;

import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Exhaustively compares the conditional stack with an independent reference over bounded directive tables.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConditionalTableTest {

    /**
     * Basic expression and structure alphabet used by the largest tables.
     */
    private static final String BASIC_ALPHABET = "TFItfiln";

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("every basic sequence through length six matches at the default limit")
    void defaultLimitMatchesReferenceExhaustively() {
        assertThat(verifyTable("", BASIC_ALPHABET, 6)).isEqualTo(299_593L);
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("every basic sequence through length six matches at nesting limit two")
    void limitTwoMatchesReferenceExhaustively() {
        assertThat(verifyTable("2", BASIC_ALPHABET, 6)).isEqualTo(299_593L);
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("every basic sequence through length five matches at nesting limit one")
    void limitOneMatchesReferenceExhaustively() {
        assertThat(verifyTable("1", BASIC_ALPHABET, 5)).isEqualTo(37_449L);
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("defined forms empty conditions and extra arguments match through length four")
    void extendedFormsMatchReferenceExhaustively() {
        assertThat(verifyTable("", "TEteLlNnDUdupq", 4)).isEqualTo(41_371L);
    }

    @Test
    @DisplayName("five hand-computed observations pin the independent reference")
    void referenceMatchesHandComputedObservations() {
        assertThat(ConditionalReference.observe(ConditionalScript.parse("")))
                .isEqualTo(new Observation(List.of(), List.of(), List.of(), List.of(), List.of()));
        assertThat(ConditionalReference.observe(ConditionalScript.parse("Ftn")))
                .isEqualTo(new Observation(
                        List.of(false, true, true),
                        List.of(Span.of(0, 6, 8)),
                        List.of(),
                        List.of("evaluate@0", "evaluate@8"),
                        List.of("active=true depth=0 opener=null", "active=true depth=1 opener=#0:1..3")));
        assertThat(ConditionalReference.observe(ConditionalScript.parse("Tin")))
                .isEqualTo(new Observation(
                        List.of(true, false, true),
                        List.of(Span.of(0, 16, 18)),
                        List.of(),
                        List.of("evaluate@0"),
                        List.of("active=true depth=0 opener=null")));
        assertThat(ConditionalReference.observe(ConditionalScript.parse("Tlln")))
                .isEqualTo(new Observation(
                        List.of(true, false, false, true),
                        List.of(Span.of(0, 14, 16), Span.of(0, 22, 24)),
                        List.of("AN0422@#0:17..21 `else` after `else` [secondary #0:9..13 the first else is here]"),
                        List.of("evaluate@0"),
                        List.of("active=true depth=0 opener=null")));
        assertThat(ConditionalReference.observe(ConditionalScript.parse("1TTnn")))
                .isEqualTo(new Observation(
                        List.of(true, false, true, true),
                        List.of(Span.of(0, 14, 16)),
                        List.of("AN0424@#0:9..11 conditional nesting too deep (limit 1)"),
                        List.of("evaluate@0"),
                        List.of("active=true depth=0 opener=null")));
    }

    /**
     * Enumerates every sequence through a maximum length and compares the two interpreters.
     *
     * @param prefix optional nesting-limit prefix
     * @param alphabet directive letters to enumerate
     * @param maximumLength inclusive maximum sequence length
     * @return the exact number of compared sequences
     */
    private static long verifyTable(@NotNull final String prefix,
            @NotNull final String alphabet,
            final int maximumLength) {
        long compared = 0L;
        long cases = 1L;
        for (int length = 0; length <= maximumLength; length++) {
            for (long ordinal = 0L; ordinal < cases; ordinal++) {
                long value = ordinal;
                final char[] symbols = new char[length];
                for (int index = length - 1; index >= 0; index--) {
                    symbols[index] = alphabet.charAt((int) (value % alphabet.length()));
                    value /= alphabet.length();
                }
                final String scriptText = prefix + new String(symbols);
                final ConditionalScript script = ConditionalScript.parse(scriptText);
                final ConditionalScript.BuiltFrame root = script.build(SourceMap.create());
                final Observation expected = ConditionalReference.observe(script, root);
                final Observation actual = new ScriptDriver(script).run(root);
                if (!actual.equals(expected)) {
                    fail("conditional table mismatch for script " + scriptText
                            + "\nexpected: " + expected + "\nactual:   " + actual);
                }
                compared++;
            }
            cases *= alphabet.length();
        }
        return compared;
    }
}
