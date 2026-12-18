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

package de.splatgames.aether.nodes.examples.snippets.runtime;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.determinism.GuestMath;
import de.splatgames.aether.nodes.runtime.determinism.GuestText;
import de.splatgames.aether.nodes.runtime.determinism.OverflowPolicy;
import org.jetbrains.annotations.NotNull;

/**
 * Supplies deterministic arithmetic and charged-text examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DeterminismSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private DeterminismSnippets() {
    }

    /**
     * Applies all three overflow policies while computing a 32-bit result through {@code long} arithmetic.
     *
     * @return the literal wrapped, saturated and trapped summary
     */
    @NotNull
    public static String overflowPolicies() {
        // @formatter:off
        // @start region="overflowPolicies"
        final int wrapped = GuestMath.narrowToInt(
                GuestMath.add(Integer.MAX_VALUE, 1L, OverflowPolicy.WRAP), OverflowPolicy.WRAP);
        final int saturated = GuestMath.narrowToInt(
                GuestMath.add(Integer.MAX_VALUE, 1L, OverflowPolicy.WRAP), OverflowPolicy.SATURATE);
        try {
            GuestMath.narrowToInt(
                    GuestMath.add(Integer.MAX_VALUE, 1L, OverflowPolicy.WRAP), OverflowPolicy.TRAP);
            return "unexpected";
        } catch (final ArithmeticException exception) {
            return wrapped + " " + saturated + " " + exception.getMessage();
        }
        // @end
        // @formatter:on
    }

    /**
     * Repeats text while charging its UTF-16 result length to an execution context.
     *
     * @return the literal repeated text and charged-unit summary
     */
    @NotNull
    public static String chargedRepeat() {
        // @formatter:off
        // @start region="chargedRepeat"
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.UNLIMITED)
                .build();
        final String repeated = GuestText.repeat("ab", 3L, context);
        return repeated + " " + context.allocationUnitsUsed();
        // @end
        // @formatter:on
    }
}
