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

package de.splatgames.aether.nodes.preprocess.text.internal;

import de.splatgames.aether.nodes.preprocess.directive.DirectiveLine;
import de.splatgames.aether.nodes.preprocess.directive.internal.ConditionalDirective;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Detects one conventional whole-resource {@code ifndef} include guard.
 *
 * <p>A valid guard has no significant input before its exact one-name opener or after its matching terminator. An
 * alternative branch at the guard group's own depth invalidates it. Nested conditionals remain valid. Opaque comments
 * are not significant because the directive recognizer reports significance only outside opaque regions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class GuardTracker {

    /**
     * Records whether guard detection is configured for this unit.
     */
    private final boolean enabled;

    /**
     * Stores the configured not-defined opening form for text recognition.
     */
    @Nullable
    private final String ifndefName;

    /**
     * Stores the current detection phase.
     */
    @NotNull
    private Phase phase = Phase.BEFORE;

    /**
     * Records whether a permanent invalidating event occurred.
     */
    private boolean valid = true;

    /**
     * Stores the candidate macro name after a valid opener.
     */
    @Nullable
    private String candidate;

    /**
     * Stores conditional depth before the guard opener.
     */
    private int baseDepth;

    /**
     * Creates one per-unit tracker whose caller classifies guard candidates.
     *
     * @param enabled whether guard detection is active
     */
    public GuardTracker(final boolean enabled) {
        this.enabled = enabled;
        this.ifndefName = null;
    }

    /**
     * Creates one per-unit tracker for text-directive recognition.
     *
     * @param enabled whether textual guard detection is active
     * @param ifndefName the configured not-defined opener, or {@code null} when unavailable
     */
    public GuardTracker(final boolean enabled, @Nullable final String ifndefName) {
        this.enabled = enabled && ifndefName != null;
        this.ifndefName = ifndefName;
    }

    /**
     * Marks significant ordinary text or an active non-conditional directive.
     */
    public void significant() {
        if (!this.enabled || !this.valid) {
            return;
        }
        if (this.phase == Phase.BEFORE || this.phase == Phase.AFTER) {
            this.valid = false;
        }
    }

    /**
     * Observes one applied conditional directive.
     *
     * @param kind the classified form
     * @param line the exact directive line
     * @param depthBefore conditional depth before applying it
     * @param depthAfter conditional depth after applying it
     * @throws NullPointerException if {@code kind} or {@code line} is {@code null}
     */
    public void conditional(@NotNull final ConditionalDirective kind,
            @NotNull final DirectiveLine line,
            final int depthBefore,
            final int depthAfter) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(line, "line");
        final String classified = kind == ConditionalDirective.IFNDEF
                && line.name().equals(this.ifndefName)
                && TextNames.isMacroName(line.argumentText()) ? line.argumentText() : null;
        this.conditional(kind, line, depthBefore, depthAfter, classified);
    }

    /**
     * Observes one applied conditional with a caller-classified guard candidate.
     *
     * <p>A non-null candidate is accepted only for an {@code ifndef} or expression {@code if} opener while no
     * significant input has preceded it. The remaining phase rules are shared with text-mode guard detection.
     *
     * @param kind the classified form
     * @param line the exact directive line
     * @param depthBefore conditional depth before applying it
     * @param depthAfter conditional depth after applying it
     * @param classifiedCandidate exact guard macro name, or {@code null} when the opener shape is not a guard
     * @throws NullPointerException if {@code kind} or {@code line} is {@code null}
     */
    public void conditional(@NotNull final ConditionalDirective kind,
            @NotNull final DirectiveLine line,
            final int depthBefore,
            final int depthAfter,
            @Nullable final String classifiedCandidate) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(line, "line");
        if (!this.enabled || !this.valid) {
            return;
        }
        if (this.phase == Phase.BEFORE) {
            if (classifiedCandidate == null
                    || (kind != ConditionalDirective.IFNDEF && kind != ConditionalDirective.IF)) {
                this.valid = false;
                return;
            }
            this.candidate = classifiedCandidate;
            this.baseDepth = depthBefore;
            this.phase = Phase.INSIDE;
            return;
        }
        if (this.phase == Phase.AFTER) {
            this.valid = false;
            return;
        }
        if ((kind == ConditionalDirective.ELIF
                || kind == ConditionalDirective.ELIFDEF
                || kind == ConditionalDirective.ELIFNDEF
                || kind == ConditionalDirective.ELSE)
                && depthBefore == this.baseDepth + 1) {
            this.valid = false;
            return;
        }
        if (kind == ConditionalDirective.ENDIF && depthAfter == this.baseDepth) {
            this.phase = Phase.AFTER;
        }
    }

    /**
     * Returns the active candidate while detection remains viable.
     *
     * @return the candidate in the inside or after phase, otherwise {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public String guardCandidate() {
        return this.enabled && this.valid && this.phase != Phase.BEFORE ? this.candidate : null;
    }

    /**
     * Returns the completed guard name at normal unit end.
     *
     * @return the candidate only for a valid, fully closed guard
     */
    @Nullable
    @Contract(pure = true)
    public String finish() {
        return this.enabled && this.valid && this.phase == Phase.AFTER ? this.candidate : null;
    }

    /**
     * Enumerates the three positions around a candidate guard group.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Phase {

        /**
         * No guard opener has been observed.
         */
        BEFORE,

        /**
         * The candidate guard group remains open.
         */
        INSIDE,

        /**
         * The candidate guard group has closed.
         */
        AFTER
    }
}
