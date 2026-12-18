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

package de.splatgames.aether.nodes.diagnostic.code;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.internal.CodeGrammar;
import de.splatgames.aether.nodes.diagnostic.message.MessageStyle;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Defines the grammar, presentation policy and optional numeric allocation ranges of diagnostic codes.
 *
 * <p>A numeric space accepts an exact two-to-four-letter prefix followed by four ASCII digits representing a number
 * from one to 9,999. An identifier space accepts its lower-case namespace, a colon and an upper-case identifier whose
 * words are separated by single underscores. Case is significant.
 *
 * <h2>Framework space</h2>
 * {@link #FRAMEWORK} reserves the {@code AN} prefix and partitions numbers 1 to 1,199 into 22 contiguous categories.
 * Numbers above that allocation are accepted by the grammar but have no category. Its documentation base is unset,
 * and its explanations use {@link ExplanationSource#classpath()}.
 *
 * <h2>Identity and thread safety</h2>
 * A built space is immutable and thread-safe. Spaces deliberately retain identity equality: two objects with the same
 * key are distinct declarations and a registry rejects that configuration rather than hiding it through value
 * equality. A {@link Builder} is mutable, reusable and confined to one thread.
 *
 * <h2>Example</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=codeEnum :
 * @SuppressWarnings("ImmutableEnumChecker")
 * enum ConfigCodes implements DiagnosticCode {
 *
 *     INVALID_PORT("MC2004", Severity.ERROR, "invalid port", null),
 *
 *     SHADOWED_KEY("MC3001", Severity.WARNING, "shadowed key",
 *             new LintInfo("shadowed-key", LintLevel.WARN, "configuration"));
 *
 *     static final CodeSpace SPACE = CodeSpace.numeric("MC")
 *             .displayName("Mini Config")
 *             .build();
 *
 *     @NotNull
 *     private final String id;
 *
 *     @NotNull
 *     private final Severity severity;
 *
 *     @NotNull
 *     private final String summary;
 *
 *     @Nullable
 *     private final LintInfo lint;
 *
 *     ConfigCodes(@NotNull final String id, @NotNull final Severity severity,
 *                 @NotNull final String summary, @Nullable final LintInfo lint) {
 *         this.id = id;
 *         this.severity = severity;
 *         this.summary = summary;
 *         this.lint = lint;
 *     }
 *
 *     @NotNull
 *     @Override
 *     public String id() {
 *         return this.id;
 *     }
 *
 *     @NotNull
 *     @Override
 *     public CodeSpace space() {
 *         return SPACE;
 *     }
 *
 *     @NotNull
 *     @Override
 *     public Severity defaultSeverity() {
 *         return this.severity;
 *     }
 *
 *     @NotNull
 *     @Override
 *     public String summary() {
 *         return this.summary;
 *     }
 *
 *     @Nullable
 *     @Override
 *     public LintInfo lint() {
 *         return this.lint;
 *     }
 *
 *     @NotNull
 *     @Override
 *     public String toString() {
 *         return this.id;
 *     }
 * }
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DiagnosticCode
 * @see CodeRange
 */
public final class CodeSpace {

    /**
     * Framework-owned numeric code space with its complete initial allocation table.
     */
    @NotNull
    public static final CodeSpace FRAMEWORK = createFramework();

    /**
     * Numeric prefix or identifier namespace.
     */
    @NotNull
    private final String key;

    /**
     * Wire grammar selected for the key.
     */
    @NotNull
    private final CodeForm form;

    /**
     * Human-readable producer or space name.
     */
    @NotNull
    private final String displayName;

    /**
     * Optional absolute directory URI used to build per-code links.
     */
    @Nullable
    private final URI documentationBase;

    /**
     * Wording policy verified for code messages.
     */
    @NotNull
    private final MessageStyle messageStyle;

    /**
     * Long-form explanation policy.
     */
    @NotNull
    private final ExplanationRequirement explanationRequirement;

    /**
     * Source used to retrieve optional long-form explanations.
     */
    @NotNull
    private final ExplanationSource explanations;

    /**
     * Sorted non-overlapping numeric allocation ranges.
     */
    @NotNull
    private final List<CodeRange> ranges;

    /**
     * Copies a reusable builder into an immutable identity.
     *
     * @param builder the validated source state
     */
    private CodeSpace(@NotNull final Builder builder) {
        this.key = builder.key;
        this.form = builder.form;
        this.displayName = builder.displayName;
        this.documentationBase = builder.documentationBase;
        this.messageStyle = builder.messageStyle;
        this.explanationRequirement = builder.explanationRequirement;
        this.explanations = builder.explanations == null
                ? ExplanationSource.classpath()
                : builder.explanations;
        final List<CodeRange> sortedRanges = new ArrayList<>(builder.ranges);
        sortedRanges.sort(Comparator.comparingInt(CodeRange::first));
        this.ranges = List.copyOf(sortedRanges);
    }

    /**
     * Starts a numeric code space with default presentation policy and no ranges.
     *
     * @param prefix two to four upper-case ASCII letters other than the reserved framework prefix
     * @return a new reusable builder
     * @throws NullPointerException if {@code prefix} is {@code null}
     * @throws IllegalArgumentException if {@code prefix} violates the grammar or is reserved
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public static Builder numeric(@NotNull final String prefix) {
        Objects.requireNonNull(prefix, "prefix");
        if (!CodeGrammar.isPrefix(prefix)) {
            throw new IllegalArgumentException("invalid numeric code prefix: " + prefix);
        }
        if (CodeGrammar.isReservedPrefix(prefix)) {
            throw new IllegalArgumentException("reserved numeric code prefix: " + prefix);
        }
        return new Builder(prefix, CodeForm.NUMERIC);
    }

    /**
     * Starts an identifier code space with default presentation policy and no ranges.
     *
     * @param namespace a lower-case hyphenated namespace of at most 32 UTF-16 units
     * @return a new reusable builder
     * @throws NullPointerException if {@code namespace} is {@code null}
     * @throws IllegalArgumentException if {@code namespace} violates the grammar or is reserved
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public static Builder identifier(@NotNull final String namespace) {
        Objects.requireNonNull(namespace, "namespace");
        if (!CodeGrammar.isNamespace(namespace)) {
            throw new IllegalArgumentException("invalid identifier code namespace: " + namespace);
        }
        if (CodeGrammar.isReservedNamespace(namespace)) {
            throw new IllegalArgumentException("reserved identifier code namespace: " + namespace);
        }
        return new Builder(namespace, CodeForm.IDENTIFIER);
    }

    /**
     * Returns the unique registry key, which is the numeric prefix or identifier namespace.
     *
     * @return the case-sensitive space key
     */
    @NotNull
    @Contract(pure = true)
    public String key() {
        return this.key;
    }

    /**
     * Returns the wire grammar used by the space.
     *
     * @return numeric or identifier form
     */
    @NotNull
    @Contract(pure = true)
    public CodeForm form() {
        return this.form;
    }

    /**
     * Returns the name shown when tools describe the code producer.
     *
     * @return the configured non-blank name
     */
    @NotNull
    @Contract(pure = true)
    public String displayName() {
        return this.displayName;
    }

    /**
     * Returns the optional directory URI used for deterministic code links.
     *
     * @return an absolute hierarchical URI ending in {@code /}, or {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public URI documentationBase() {
        return this.documentationBase;
    }

    /**
     * Returns the wording policy verified for summaries and templates.
     *
     * @return the configured message style
     */
    @NotNull
    @Contract(pure = true)
    public MessageStyle messageStyle() {
        return this.messageStyle;
    }

    /**
     * Returns which non-bug codes require Markdown explanations.
     *
     * @return the configured explanation requirement
     */
    @NotNull
    @Contract(pure = true)
    public ExplanationRequirement explanationRequirement() {
        return this.explanationRequirement;
    }

    /**
     * Returns the configured source for optional Markdown explanations.
     *
     * <p>A builder that does not set a source uses the shared {@link ExplanationSource#classpath()} source. The same
     * source instance is returned for every call.
     *
     * @return the configured source, never {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public ExplanationSource explanations() {
        return this.explanations;
    }

    /**
     * Finds the optional Markdown explanation for a code accepted by the space.
     *
     * <p>A code owned by another space or carrying a malformed id returns {@code null} without consulting the
     * configured source. An accepted code owned by this space is delegated to {@link #explanations()}; exceptions from
     * that source propagate unchanged. The default class-path source performs one bounded resource read of at most
     * 65,537 bytes.
     *
     * @param code the code whose explanation is requested
     * @return Markdown text, or {@code null} when the id is foreign or no explanation exists
     * @throws NullPointerException if {@code code} is {@code null}
     * @throws IllegalArgumentException if a delegated source rejects the code or its id
     * @throws IllegalStateException if a delegated resource cannot be read, is oversized or is malformed
     */
    @Nullable
    @Blocking
    public String explanation(@NotNull final DiagnosticCode code) {
        Objects.requireNonNull(code, "code");
        if (code.space() != this || !this.accepts(code.id())) {
            return null;
        }
        return this.explanations.find(code);
    }

    /**
     * Returns numeric allocation ranges sorted by their first endpoint.
     *
     * @return an unmodifiable list, empty for identifier spaces and unrestricted numeric spaces
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<CodeRange> ranges() {
        return this.ranges;
    }

    /**
     * Reports whether an id exactly follows the space's case-sensitive ASCII grammar.
     *
     * <p>A numeric space accepts all non-zero four-digit suffixes even when no allocation range contains them.
     * Runtime is linear in the bounded id length and performs no allocation.
     *
     * @param id the wire id to validate
     * @return {@code true} when the id belongs to this space
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @Contract(pure = true)
    public boolean accepts(@NotNull final String id) {
        Objects.requireNonNull(id, "id");
        return this.form == CodeForm.NUMERIC
                ? CodeGrammar.numericSuffix(id, this.key) >= 0
                : CodeGrammar.isIdentifier(id, this.key);
    }

    /**
     * Builds a documentation URI by appending an id owned by this space to the configured base string.
     *
     * <p>String concatenation is deliberate: URI resolution treats an identifier id containing a colon as an absolute
     * URI rather than a path segment. Every character admitted by either id grammar is legal in a URI path segment.
     *
     * @param code the code whose documentation is requested
     * @return the code URI, or {@code null} when no base is set, the code is not owned by this space or its id is
     *         rejected by this space
     * @throws NullPointerException if {@code code} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public URI documentationFor(@NotNull final DiagnosticCode code) {
        Objects.requireNonNull(code, "code");
        if (this.documentationBase == null || code.space() != this || !this.accepts(code.id())) {
            return null;
        }
        return URI.create(this.documentationBase.toString() + code.id());
    }

    /**
     * Finds the numeric allocation category containing a code.
     *
     * <p>The method scans the stored ranges linearly. Identifier spaces, codes owned by another space, malformed ids
     * and unallocated numbers return {@code null}.
     *
     * @param code the code to classify
     * @return the containing range, or {@code null} when none applies
     * @throws NullPointerException if {@code code} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public CodeRange rangeOf(@NotNull final DiagnosticCode code) {
        Objects.requireNonNull(code, "code");
        if (this.form != CodeForm.NUMERIC || code.space() != this) {
            return null;
        }
        final int number = CodeGrammar.numericSuffix(code.id(), this.key);
        if (number < 0) {
            return null;
        }
        for (final CodeRange range : this.ranges) {
            if (range.contains(number)) {
                return range;
            }
        }
        return null;
    }

    /**
     * Creates an ad hoc code belonging to the space without registering it.
     *
     * <p>Numeric declarations need not fall into an allocation range. Summary length and wording are verifier concerns.
     *
     * @param idOrIdent the complete accepted wire id
     * @param defaultSeverity the default severity
     * @param summary the non-blank English summary
     * @return a new immutable code value
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the id is foreign or malformed, or the summary is blank
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public DiagnosticCode declare(@NotNull final String idOrIdent, @NotNull final Severity defaultSeverity,
                                  @NotNull final String summary) {
        return this.declare(idOrIdent, defaultSeverity, summary, null, false);
    }

    /**
     * Creates an ad hoc code with a reusable message template without registering it.
     *
     * <p>Numeric declarations need not fall into an allocation range. Summary length and wording are verifier concerns.
     * Template syntax, the 4,096 UTF-16-unit pattern limit and the 16-name limit are enforced by
     * {@link MessageTemplate#of(String)}.
     *
     * @param idOrIdent the complete accepted wire id
     * @param defaultSeverity the default severity
     * @param summary the non-blank English summary
     * @param pattern the message-template pattern
     * @return a new immutable code value whose {@link DiagnosticCode#template()} is non-null
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the id is foreign or malformed, the summary is blank, or {@code pattern}
     *         violates the message-template grammar or limits
     */
    @NotNull
    @Contract(value = "_, _, _, _ -> new", pure = true)
    public DiagnosticCode declare(@NotNull final String idOrIdent, @NotNull final Severity defaultSeverity,
                                  @NotNull final String summary, @NotNull final String pattern) {
        return this.declare(idOrIdent, defaultSeverity, summary, pattern, true);
    }

    /**
     * Validates shared declaration arguments in parameter order and optionally parses a message template.
     *
     * @param idOrIdent the candidate wire id
     * @param defaultSeverity the candidate severity
     * @param summary the candidate summary
     * @param pattern the optional template pattern
     * @param patternRequired whether {@code pattern} must be non-null
     * @return a new immutable ad hoc code
     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the id is foreign or malformed, the summary is blank, or the template is
     *         malformed
     */
    @NotNull
    private DiagnosticCode declare(@NotNull final String idOrIdent, @NotNull final Severity defaultSeverity,
                                   @NotNull final String summary, @Nullable final String pattern,
                                   final boolean patternRequired) {
        Objects.requireNonNull(idOrIdent, "idOrIdent");
        Objects.requireNonNull(defaultSeverity, "defaultSeverity");
        Objects.requireNonNull(summary, "summary");
        if (patternRequired) {
            Objects.requireNonNull(pattern, "pattern");
        }
        if (!this.accepts(idOrIdent)) {
            throw new IllegalArgumentException(
                    "code " + idOrIdent + " does not match " + this.form + " space " + this.key);
        }
        if (summary.isBlank()) {
            throw new IllegalArgumentException("diagnostic code summary must not be blank: " + idOrIdent);
        }
        final MessageTemplate template = pattern == null ? null : MessageTemplate.of(pattern);
        return new DeclaredCode(this, idOrIdent, defaultSeverity, summary, template);
    }

    /**
     * Returns the space key for compact debugging and configuration messages.
     *
     * @return the same value as {@link #key()}
     */
    @NotNull
    @Override
    public String toString() {
        return this.key;
    }

    /**
     * Builds the reserved framework space without exposing its prefix through the public factory.
     *
     * @return the immutable framework identity
     */
    @NotNull
    private static CodeSpace createFramework() {
        return new Builder("AN", CodeForm.NUMERIC)
                .displayName("Aether Nodes")
                .messageStyle(MessageStyle.LOWERCASE_NO_PERIOD)
                .explanationRequirement(ExplanationRequirement.ERRORS_AND_WARNINGS)
                .range(1, 99, "source, loading, resources, source limits")
                .range(100, 199, "lexing")
                .range(200, 299, "parsing")
                .range(300, 399, "syntax trees, tree utilities, attributes")
                .range(400, 499, "preprocessing (includes, macros, conditionals, hygiene, pattern macros)")
                .range(500, 549, "pipeline, queries (batch and incremental), analysis")
                .range(550, 599, "IR")
                .range(600, 699, "control budgets, runtime")
                .range(700, 749, "emit, jvm")
                .range(750, 779, "wasm")
                .range(780, 799, "process (exec, toolchain, isolation)")
                .range(800, 889, "driver, maven plugin")
                .range(890, 899, "driver diagnostic output, explain")
                .range(900, 919, "format")
                .range(920, 949, "json, json-rpc")
                .range(950, 969, "ide")
                .range(970, 989, "lsp")
                .range(990, 999, "lsp diagnostic mapping")
                .range(1_000, 1_019, "kit-lines")
                .range(1_020, 1_059, "kit-config")
                .range(1_060, 1_099, "kit-jvmsig")
                .range(1_100, 1_199, "diagnostics infrastructure")
                .build();
    }

    /**
     * Accumulates validated code-space presentation and range metadata.
     *
     * <p>A builder starts with its key as display name, lower-case-no-period message style, no explanation requirement,
     * no documentation base, the class-path explanation source and no ranges. It is reusable: every {@link #build()}
     * returns a distinct immutable space. Instances are confined to one thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * Validated numeric prefix or identifier namespace.
         */
        @NotNull
        private final String key;

        /**
         * Immutable wire form selected by the factory.
         */
        @NotNull
        private final CodeForm form;

        /**
         * Current non-blank display name.
         */
        @NotNull
        private String displayName;

        /**
         * Current optional documentation directory URI.
         */
        @Nullable
        private URI documentationBase;

        /**
         * Current message wording policy.
         */
        @NotNull
        private MessageStyle messageStyle = MessageStyle.LOWERCASE_NO_PERIOD;

        /**
         * Current explanation coverage requirement.
         */
        @NotNull
        private ExplanationRequirement explanationRequirement = ExplanationRequirement.NONE;

        /**
         * Explicit explanation source, or {@code null} while the class-path default applies.
         */
        @Nullable
        private ExplanationSource explanations;

        /**
         * Validated non-overlapping ranges in insertion order.
         */
        @NotNull
        private final List<CodeRange> ranges = new ArrayList<>();

        /**
         * Creates defaults for an already validated key and form.
         *
         * @param key the numeric prefix or identifier namespace
         * @param form the selected wire form
         */
        private Builder(@NotNull final String key, @NotNull final CodeForm form) {
            this.key = key;
            this.form = form;
            this.displayName = key;
        }

        /**
         * Sets the human-readable producer or space name.
         *
         * @param name a non-blank name of at most 64 UTF-16 units
         * @return this builder
         * @throws NullPointerException if {@code name} is {@code null}
         * @throws IllegalArgumentException if {@code name} is blank or longer than 64 UTF-16 units
         */
        @NotNull
        @Contract("_ -> this")
        public Builder displayName(@NotNull final String name) {
            Objects.requireNonNull(name, "name");
            if (name.isBlank() || name.length() > 64) {
                throw new IllegalArgumentException("invalid code space display name: " + name);
            }
            this.displayName = name;
            return this;
        }

        /**
         * Sets or clears the absolute directory URI used for per-code documentation links.
         *
         * @param base an absolute hierarchical URI without a fragment and ending in {@code /}, or {@code null}
         * @return this builder
         * @throws IllegalArgumentException if a non-null URI is relative, opaque, has a fragment or lacks a trailing
         *         slash
         */
        @NotNull
        @Contract("_ -> this")
        public Builder documentationBase(@Nullable final URI base) {
            if (base != null && (!base.isAbsolute() || base.isOpaque() || base.getFragment() != null
                    || !base.toString().endsWith("/"))) {
                throw new IllegalArgumentException("invalid documentation base URI: " + base);
            }
            this.documentationBase = base;
            return this;
        }

        /**
         * Sets the wording policy verified for declared code messages.
         *
         * @param style the message style
         * @return this builder
         * @throws NullPointerException if {@code style} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder messageStyle(@NotNull final MessageStyle style) {
            this.messageStyle = Objects.requireNonNull(style, "style");
            return this;
        }

        /**
         * Sets which non-bug codes require long-form explanations.
         *
         * @param requirement the explanation policy
         * @return this builder
         * @throws NullPointerException if {@code requirement} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder explanationRequirement(@NotNull final ExplanationRequirement requirement) {
            this.explanationRequirement = Objects.requireNonNull(requirement, "requirement");
            return this;
        }

        /**
         * Sets the source used to retrieve optional Markdown explanations.
         *
         * <p>The setting cannot be cleared on the same builder. A fresh builder restores the default
         * {@link ExplanationSource#classpath()} source. Already-built spaces retain their source.
         *
         * @param source the explanation source
         * @return this builder
         * @throws NullPointerException if {@code source} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder explanations(@NotNull final ExplanationSource source) {
            this.explanations = Objects.requireNonNull(source, "source");
            return this;
        }

        /**
         * Adds a non-overlapping inclusive allocation range to a numeric space.
         *
         * @param first the first suffix from one to 9,999
         * @param last the last suffix from one to 9,999
         * @param category the non-blank category of at most 120 UTF-16 units
         * @return this builder
         * @throws NullPointerException if {@code category} is {@code null}
         * @throws IllegalArgumentException if the space is identifier-form, the range or category is invalid, or it
         *         overlaps an existing range
         */
        @NotNull
        @Contract("_, _, _ -> this")
        public Builder range(final int first, final int last, @NotNull final String category) {
            Objects.requireNonNull(category, "category");
            if (this.form == CodeForm.IDENTIFIER) {
                throw new IllegalArgumentException("identifier code space " + this.key + " cannot have ranges");
            }
            final CodeRange candidate = new CodeRange(first, last, category);
            for (final CodeRange existing : this.ranges) {
                if (candidate.first() <= existing.last() && existing.first() <= candidate.last()) {
                    throw new IllegalArgumentException(
                            "code range " + candidate + " overlaps existing range " + existing);
                }
            }
            this.ranges.add(candidate);
            return this;
        }

        /**
         * Copies the current builder state into a distinct immutable space.
         *
         * @return a new code-space identity
         */
        @NotNull
        @CheckReturnValue
        @Contract(value = "-> new", pure = true)
        public CodeSpace build() {
            return new CodeSpace(this);
        }
    }
}
