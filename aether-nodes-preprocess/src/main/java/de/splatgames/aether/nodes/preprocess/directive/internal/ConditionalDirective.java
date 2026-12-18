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

import de.splatgames.aether.nodes.preprocess.directive.ConditionalKeywords;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Classifies the eight structural conditional directive forms shared by preprocessing engines.
 *
 * <p>The enum gives the state machine a closed, syntax-independent vocabulary. Keyword spelling remains supplied by a
 * {@link ConditionalKeywords} value. Constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public enum ConditionalDirective {

    /**
     * Opens an expression-tested group.
     */
    IF,

    /**
     * Opens a group selected when a name is defined.
     */
    IFDEF,

    /**
     * Opens a group selected when a name is not defined.
     */
    IFNDEF,

    /**
     * Starts a subsequent expression-tested branch.
     */
    ELIF,

    /**
     * Starts a subsequent branch selected when a name is defined.
     */
    ELIFDEF,

    /**
     * Starts a subsequent branch selected when a name is not defined.
     */
    ELIFNDEF,

    /**
     * Starts the final alternative branch.
     */
    ELSE,

    /**
     * Terminates the current source unit's innermost group.
     */
    ENDIF;

    /**
     * Reports whether the form opens a new conditional group.
     *
     * @return {@code true} for {@link #IF}, {@link #IFDEF}, and {@link #IFNDEF}
     */
    @Contract(pure = true)
    public boolean opens() {
        return this == IF || this == IFDEF || this == IFNDEF;
    }

    /**
     * Reports whether the form starts a subsequent tested branch.
     *
     * @return {@code true} for {@link #ELIF}, {@link #ELIFDEF}, and {@link #ELIFNDEF}
     */
    @Contract(pure = true)
    public boolean branches() {
        return this == ELIF || this == ELIFDEF || this == ELIFNDEF;
    }

    /**
     * Returns the configured spelling corresponding to the form.
     *
     * @param keywords the complete keyword configuration
     * @return the matching spelling, or {@code null} when this defined-name form is disabled
     * @throws NullPointerException if {@code keywords} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public String keyword(@NotNull final ConditionalKeywords keywords) {
        Objects.requireNonNull(keywords, "keywords");
        return switch (this) {
            case IF -> keywords.ifName();
            case IFDEF -> keywords.ifdefName();
            case IFNDEF -> keywords.ifndefName();
            case ELIF -> keywords.elifName();
            case ELIFDEF -> keywords.elifdefName();
            case ELIFNDEF -> keywords.elifndefName();
            case ELSE -> keywords.elseName();
            case ENDIF -> keywords.endifName();
        };
    }
}
