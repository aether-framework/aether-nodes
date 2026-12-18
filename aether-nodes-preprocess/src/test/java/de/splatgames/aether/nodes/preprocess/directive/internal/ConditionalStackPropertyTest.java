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

import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.SplittableRandom;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Compares seeded scripts with includes and checks range and final-state invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConditionalStackPropertyTest {

    /**
     * Directive and frame characters sampled by the deterministic generator.
     */
    private static final String ALPHABET = "TFIEtfieLlNnDUdupq{}";

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("ten thousand seeded scripts with include frames match the reference and invariants")
    void seededScriptsMatchReferenceAndInvariants() {
        final SplittableRandom random = new SplittableRandom(0x5EED_C0DEL);
        for (int sample = 0; sample < 10_000; sample++) {
            final String scriptText = generate(random);
            final ConditionalScript script = ConditionalScript.parse(scriptText);
            final ScriptDriver driver = new ScriptDriver(script);
            final Observation actual = driver.run();
            final Observation expected = ConditionalReference.observe(script);
            if (!actual.equals(expected)) {
                fail("conditional property mismatch for script " + scriptText
                        + "\nexpected: " + expected + "\nactual:   " + actual);
            }
            assertInvariants(scriptText, driver, actual);
        }
    }

    @Test
    @DisplayName("host callbacks inside includes see enclosing and local conditional state")
    void hostCallbacksInsideIncludesSeeEnclosingAndLocalState() {
        final Observation observation = new ScriptDriver(ConditionalScript.parse("T{Ftn}n")).run();

        assertThat(observation.hostState()).containsExactly(
                "active=true depth=0 opener=null",
                "active=true depth=1 opener=#0:1..3",
                "active=true depth=2 opener=#1:1..3");
    }

    /**
     * Generates one bounded script with either a small or default nesting limit.
     *
     * @param random the deterministic source of choices
     * @return the compact script text
     */
    @NotNull
    private static String generate(@NotNull final SplittableRandom random) {
        final StringBuilder text = new StringBuilder();
        final int limitChoice = random.nextInt(5);
        if (limitChoice > 0) {
            text.append((char) ('0' + limitChoice));
        }
        final int length = random.nextInt(41);
        for (int index = 0; index < length; index++) {
            text.append(ALPHABET.charAt(random.nextInt(ALPHABET.length())));
        }
        return text.toString();
    }

    /**
     * Checks range ordering, bounds, non-overlap, and empty final stack state.
     *
     * @param scriptText the script named in assertion descriptions
     * @param driver the completed driver
     * @param observation the driver's observation
     */
    static void assertInvariants(@NotNull final String scriptText,
            @NotNull final ScriptDriver driver,
            @NotNull final Observation observation) {
        final List<Integer> lengths = driver.unitLengths();
        final int[] previousEnds = new int[lengths.size()];
        for (final Span range : observation.ranges()) {
            final int unit = range.unit().index();
            assertThat(unit).as("range unit for %s", scriptText).isLessThan(lengths.size());
            assertThat(range.start()).as("range start for %s", scriptText).isLessThan(range.end());
            assertThat(range.end()).as("range end for %s", scriptText).isLessThanOrEqualTo(lengths.get(unit));
            assertThat(range.start()).as("range order for %s", scriptText)
                    .isGreaterThanOrEqualTo(previousEnds[unit]);
            previousEnds[unit] = range.end();
        }
        assertThat(driver.finalDepth()).as("final depth for %s", scriptText).isZero();
        assertThat(driver.finalFrameDepth()).as("final frame depth for %s", scriptText).isZero();
        assertThat(driver.finalInnermostOpener()).as("final opener for %s", scriptText).isNull();
    }
}
