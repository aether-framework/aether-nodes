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

package de.splatgames.aether.nodes.driver.input;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Configures portable glob matching for letter case and leading-dot path segments.
 *
 * <p>Case-insensitive matching uses Unicode simple case folding rather than locale-sensitive text conversion. When
 * {@link #dotfiles()} is {@code false}, a wildcard never matches the dot that starts a path segment; an explicit
 * literal dot still matches it. Values are immutable and thread-safe.
 *
 * @param caseInsensitive whether literals and character classes ignore simple case differences
 * @param dotfiles whether wildcard elements may match a leading dot in a path segment
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record GlobOptions(boolean caseInsensitive, boolean dotfiles) {

    /**
     * Shared options for anchored, case-sensitive matching that omits wildcard-selected dotfiles.
     */
    @NotNull
    private static final GlobOptions DEFAULTS = new GlobOptions(false, false);

    /**
     * Returns the standard scanner options.
     *
     * @return shared case-sensitive options with wildcard dotfile matching disabled
     */
    @NotNull
    @Contract(pure = true)
    public static GlobOptions defaults() {
        return DEFAULTS;
    }
}
