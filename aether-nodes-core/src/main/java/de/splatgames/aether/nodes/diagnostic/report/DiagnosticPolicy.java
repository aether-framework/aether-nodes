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

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

/**
 * Defines immutable severity mapping, suppression, deduplication and visibility limits for a collector.
 *
 * <p>An error or bug is never lowered or suppressed. A zero error or warning limit means unlimited. Exact
 * deduplication compares complete diagnostic values and ignores creation-site provenance. Selector entries may name a
 * code id, lint name or lint group; a {@link LintLevel#FORBID} entry is sticky while a builder is reused.
 *
 * <h2>Presets and customization</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=policyPreset :
 * final DiagnosticPolicy policy = DiagnosticPolicy.COMMAND_LINE.toBuilder()
 *         .errorLimit(20)
 *         .warningsAsErrors(true)
 *         .level("unused", LintLevel.ALLOW)
 *         .build();
 * return policy.errorLimit() + ":" + policy.warningsAsErrors();
 * }
 * <!-- @formatter:on -->
 * {@link #DEFAULT} is suitable for libraries and interactive tooling, {@link #COMMAND_LINE} bounds visible errors and
 * warnings at 100 each, and {@link #TESTING} disables limits and deduplication.
 *
 * <h2>Thread safety</h2>
 * Policies are immutable and thread-safe. A {@link Builder} is reusable and confined to one thread; each
 * {@link Builder#build()} call copies configured levels into an independent policy.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Diagnostics#create(DiagnosticPolicy)
 */
public final class DiagnosticPolicy {

    /**
     * Unlimited library and language-server preset with exact deduplication.
     */
    @NotNull
    public static final DiagnosticPolicy DEFAULT = builder().build();

    /**
     * Command-line preset limiting visible errors and warnings to 100 each.
     */
    @NotNull
    public static final DiagnosticPolicy COMMAND_LINE = builder().errorLimit(100).warningLimit(100).build();

    /**
     * Test preset retaining duplicate diagnostics without visibility limits.
     */
    @NotNull
    public static final DiagnosticPolicy TESTING = builder().deduplication(Deduplication.NONE).build();

    /**
     * Maximum visible errors, or zero for unlimited.
     */
    private final int errorLimit;

    /**
     * Maximum visible warnings, or zero for unlimited.
     */
    private final int warningLimit;

    /**
     * Duplicate handling mode.
     */
    @NotNull
    private final Deduplication deduplication;

    /**
     * Whether effective warnings become errors.
     */
    private final boolean warningsAsErrors;

    /**
     * Lowest non-error severity retained.
     */
    @NotNull
    private final Severity minimumSeverity;

    /**
     * Whether collectors capture diagnostic and builder creation frames.
     */
    private final boolean trackCreationSites;

    /**
     * Source-local lint policy.
     */
    @NotNull
    private final SuppressionProvider suppressions;

    /**
     * Selector levels used only for direct lookup.
     */
    @NotNull
    private final Map<String, LintLevel> levels;

    /**
     * Copies one reusable builder into an immutable policy.
     *
     * @param builder the current builder state
     */
    private DiagnosticPolicy(@NotNull final Builder builder) {
        this.errorLimit = builder.errorLimit;
        this.warningLimit = builder.warningLimit;
        this.deduplication = builder.deduplication;
        this.warningsAsErrors = builder.warningsAsErrors;
        this.minimumSeverity = builder.minimumSeverity;
        this.trackCreationSites = builder.trackCreationSites;
        this.suppressions = builder.suppressions;
        this.levels = builder.levels.isEmpty()
                ? Map.of()
                : Collections.unmodifiableMap(new HashMap<>(builder.levels));
    }

    /**
     * Starts a reusable builder with the {@link #DEFAULT} setting values.
     *
     * @return a new policy builder
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Starts a reusable builder containing every setting of this policy.
     *
     * @return a new independent builder
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public Builder toBuilder() {
        return new Builder(this);
    }

    /**
     * Returns the maximum number of visible error diagnostics.
     *
     * @return the non-negative limit; {@code 0} means unlimited
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int errorLimit() {
        return this.errorLimit;
    }

    /**
     * Returns the maximum number of visible warning diagnostics.
     *
     * @return the non-negative limit; {@code 0} means unlimited
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int warningLimit() {
        return this.warningLimit;
    }

    /**
     * Returns how structurally equal diagnostics are handled.
     *
     * @return the immutable deduplication mode
     */
    @NotNull
    @Contract(pure = true)
    public Deduplication deduplication() {
        return this.deduplication;
    }

    /**
     * Reports whether effective warnings are promoted to errors before minimum-severity filtering.
     *
     * @return {@code true} when warnings become errors
     */
    @Contract(pure = true)
    public boolean warningsAsErrors() {
        return this.warningsAsErrors;
    }

    /**
     * Returns the lowest hint, information or warning severity that remains enabled.
     *
     * @return {@link Severity#HINT}, {@link Severity#INFO} or {@link Severity#WARNING}
     */
    @NotNull
    @Contract(pure = true)
    public Severity minimumSeverity() {
        return this.minimumSeverity;
    }

    /**
     * Reports whether collectors capture caller frames for diagnostics and leaked builders.
     *
     * @return {@code true} when creation-site tracking is enabled
     */
    @Contract(pure = true)
    public boolean trackCreationSites() {
        return this.trackCreationSites;
    }

    /**
     * Returns the provider consulted for non-forbidden lint occurrences.
     *
     * @return the immutable provider reference
     */
    @NotNull
    @Contract(pure = true)
    public SuppressionProvider suppressions() {
        return this.suppressions;
    }

    /**
     * Finds the configured level for an exact code-id, lint-name or lint-group selector.
     *
     * @param codeIdLintNameOrGroup the exact selector used when configuring the policy
     * @return the configured level, or {@code null} when the selector has no entry
     * @throws NullPointerException if {@code codeIdLintNameOrGroup} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public LintLevel configuredLevel(@NotNull final String codeIdLintNameOrGroup) {
        return this.levels.get(Objects.requireNonNull(codeIdLintNameOrGroup, "codeIdLintNameOrGroup"));
    }

    /**
     * Returns a bounded summary of scalar settings without enumerating selectors.
     *
     * @return a stable policy summary
     */
    @NotNull
    @Override
    public String toString() {
        return "DiagnosticPolicy[errorLimit=" + this.errorLimit
                + ", warningLimit=" + this.warningLimit
                + ", deduplication=" + this.deduplication
                + ", warningsAsErrors=" + this.warningsAsErrors
                + ", minimumSeverity=" + this.minimumSeverity
                + ", trackCreationSites=" + this.trackCreationSites
                + ", levels=" + this.levels.size() + "]";
    }

    /**
     * Accumulates policy settings and creates independent immutable snapshots.
     *
     * <p>Instances are reusable and confined to one thread. A selector configured as {@link LintLevel#FORBID} cannot
     * be replaced by a later call on the same builder.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see DiagnosticPolicy#builder()
     */
    public static final class Builder {

        /**
         * Current maximum visible error count.
         */
        private int errorLimit;

        /**
         * Current maximum visible warning count.
         */
        private int warningLimit;

        /**
         * Current duplicate handling mode.
         */
        @NotNull
        private Deduplication deduplication = Deduplication.EXACT;

        /**
         * Current warning-promotion flag.
         */
        private boolean warningsAsErrors;

        /**
         * Current lowest enabled non-error severity.
         */
        @NotNull
        private Severity minimumSeverity = Severity.HINT;

        /**
         * Current creation-site tracking flag.
         */
        private boolean trackCreationSites;

        /**
         * Current source-local override provider.
         */
        @NotNull
        private SuppressionProvider suppressions = SuppressionProvider.none();

        /**
         * Mutable selector levels copied by each build.
         */
        @NotNull
        private final Map<String, LintLevel> levels = new HashMap<>();

        /**
         * Creates a builder with the default setting values.
         */
        private Builder() {
        }

        /**
         * Copies every setting from an immutable policy.
         *
         * @param policy the source policy
         */
        private Builder(@NotNull final DiagnosticPolicy policy) {
            this.errorLimit = policy.errorLimit;
            this.warningLimit = policy.warningLimit;
            this.deduplication = policy.deduplication;
            this.warningsAsErrors = policy.warningsAsErrors;
            this.minimumSeverity = policy.minimumSeverity;
            this.trackCreationSites = policy.trackCreationSites;
            this.suppressions = policy.suppressions;
            this.levels.putAll(policy.levels);
        }

        /**
         * Sets the maximum number of visible errors.
         *
         * @param limit the non-negative limit; {@code 0} means unlimited
         * @return this builder
         * @throws IllegalArgumentException if {@code limit} is negative
         */
        @NotNull
        @Contract("_ -> this")
        public Builder errorLimit(@Range(from = 0, to = Integer.MAX_VALUE) final int limit) {
            if (limit < 0) {
                throw new IllegalArgumentException("error limit must be non-negative: " + limit);
            }
            this.errorLimit = limit;
            return this;
        }

        /**
         * Sets the maximum number of visible warnings.
         *
         * @param limit the non-negative limit; {@code 0} means unlimited
         * @return this builder
         * @throws IllegalArgumentException if {@code limit} is negative
         */
        @NotNull
        @Contract("_ -> this")
        public Builder warningLimit(@Range(from = 0, to = Integer.MAX_VALUE) final int limit) {
            if (limit < 0) {
                throw new IllegalArgumentException("warning limit must be non-negative: " + limit);
            }
            this.warningLimit = limit;
            return this;
        }

        /**
         * Sets how exact duplicate values are handled.
         *
         * @param mode the duplicate handling mode
         * @return this builder
         * @throws NullPointerException if {@code mode} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder deduplication(@NotNull final Deduplication mode) {
            this.deduplication = Objects.requireNonNull(mode, "mode");
            return this;
        }

        /**
         * Sets whether warnings are promoted to errors.
         *
         * @param enabled whether warning promotion is enabled
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder warningsAsErrors(final boolean enabled) {
            this.warningsAsErrors = enabled;
            return this;
        }

        /**
         * Sets the lowest enabled non-error severity.
         *
         * @param severity {@link Severity#HINT}, {@link Severity#INFO} or {@link Severity#WARNING}
         * @return this builder
         * @throws NullPointerException if {@code severity} is {@code null}
         * @throws IllegalArgumentException if {@code severity} is {@link Severity#ERROR} or {@link Severity#BUG}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder minimumSeverity(@NotNull final Severity severity) {
            Objects.requireNonNull(severity, "severity");
            if (severity.isError()) {
                throw new IllegalArgumentException("minimum severity never exceeds WARNING: " + severity);
            }
            this.minimumSeverity = severity;
            return this;
        }

        /**
         * Sets whether collectors capture diagnostic and builder creation frames.
         *
         * @param enabled whether creation sites are captured
         * @return this builder
         */
        @NotNull
        @Contract("_ -> this")
        public Builder trackCreationSites(final boolean enabled) {
            this.trackCreationSites = enabled;
            return this;
        }

        /**
         * Sets the source-local lint-level provider.
         *
         * @param provider the provider consulted for lint occurrences
         * @return this builder
         * @throws NullPointerException if {@code provider} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder suppressions(@NotNull final SuppressionProvider provider) {
            this.suppressions = Objects.requireNonNull(provider, "provider");
            return this;
        }

        /**
         * Configures one exact code-id, lint-name or lint-group selector.
         *
         * <p>A previous {@link LintLevel#FORBID} value is sticky and silently ignores replacement attempts. Other
         * repeated selectors use the last supplied value. The selector is retained verbatim.
         *
         * @param codeIdLintNameOrGroup the non-blank exact selector
         * @param level the configured level
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if {@code codeIdLintNameOrGroup} is blank
         */
        @NotNull
        @Contract("_, _ -> this")
        public Builder level(@NotNull final String codeIdLintNameOrGroup, @NotNull final LintLevel level) {
            Objects.requireNonNull(codeIdLintNameOrGroup, "codeIdLintNameOrGroup");
            Objects.requireNonNull(level, "level");
            if (codeIdLintNameOrGroup.isBlank()) {
                throw new IllegalArgumentException("diagnostic policy selector must not be blank");
            }
            if (this.levels.get(codeIdLintNameOrGroup) != LintLevel.FORBID) {
                this.levels.put(codeIdLintNameOrGroup, level);
            }
            return this;
        }

        /**
         * Configures one code by its stable id.
         *
         * @param code the code whose id becomes the selector
         * @param level the configured level
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Contract("_, _ -> this")
        public Builder level(@NotNull final DiagnosticCode code, @NotNull final LintLevel level) {
            Objects.requireNonNull(code, "code");
            return this.level(code.id(), level);
        }

        /**
         * Copies the current settings into an independent immutable policy.
         *
         * @return a new policy snapshot
         */
        @NotNull
        @CheckReturnValue
        @Contract(value = "-> new", pure = true)
        public DiagnosticPolicy build() {
            return new DiagnosticPolicy(this);
        }
    }
}
