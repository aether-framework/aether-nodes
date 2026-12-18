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

package de.splatgames.aether.nodes.diagnostic.report;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Captures the first caller frame outside the diagnostic implementation without retaining class references.
 *
 * <p>Capture uses a shared default {@link StackWalker}; creation-site tracking is disabled by default because walking a
 * stack is substantially more work than the collector's normal field-only success path.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CreationSites {

    /**
     * Package prefix excluded from captured user frames.
     */
    @NotNull
    private static final String DIAGNOSTIC_PREFIX = "de.splatgames.aether.nodes.diagnostic.";

    /**
     * Shared walker without class-retention options.
     */
    @NotNull
    private static final StackWalker WALKER = StackWalker.getInstance();

    /**
     * Prevents instances of the stateless capture utility.
     */
    private CreationSites() {
    }

    /**
     * Finds the first frame whose class is outside the diagnostic package tree.
     *
     * @return a {@link StackTraceElement#toString()} value, or {@code null} when no external frame exists
     */
    @Nullable
    @Contract(pure = true)
    static String capture() {
        return WALKER.walk(frames -> frames
                .filter(frame -> !frame.getClassName().startsWith(DIAGNOSTIC_PREFIX))
                .findFirst()
                .map(frame -> frame.toStackTraceElement().toString())
                .orElse(null));
    }
}
