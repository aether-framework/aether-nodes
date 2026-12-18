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
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Stores immutable common metadata for one enum-declared diagnostic code.
 *
 * <p>An enum implementing {@link CodeDeclaration} keeps one specification per constant and returns it from
 * {@link CodeDeclaration#spec()}. The specification validates only that its id and summary are non-blank. Its owning
 * {@link CodeSpace} and tools such as a code-space verifier validate the id's wire form and allocation.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=codeDeclaration :
 * @SuppressWarnings("ImmutableEnumChecker")
 * enum DeclaredCodes implements CodeDeclaration {
 *
 *     MISSING(CodeSpec.of("DC0001", Severity.ERROR, "missing value")),
 *
 *     INVALID(CodeSpec.of("DC0002", Severity.ERROR, "invalid value", "value {value} is invalid"));
 *
 *     @NotNull
 *     static final CodeSpace SPACE = CodeSpace.numeric("DC").build();
 *
 *     @NotNull
 *     private final CodeSpec spec;
 *
 *     DeclaredCodes(@NotNull final CodeSpec spec) {
 *         this.spec = spec;
 *     }
 *
 *     @NotNull
 *     @Override
 *     public CodeSpec spec() {
 *         return this.spec;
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
 *     public String toString() {
 *         return this.spec.id();
 *     }
 * }
 *
 * final Message message = DeclaredCodes.INVALID.message(Arg.code("value", "?"));
 * return DeclaredCodes.INVALID + ": " + message.toPlainString();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Identity and thread safety</h2>
 * Values compare all four components structurally. They are immutable and thread-safe; parsed message templates are
 * reusable across diagnostic emissions.
 *
 * <h2>Performance</h2>
 * A templated factory runs in time linear in the pattern's bounded length. The template-free factory and every accessor
 * take constant time.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CodeDeclaration
 */
public final class CodeSpec {

    /**
     * Stable wire id or identifier supplied by the declaring enum.
     */
    @NotNull
    private final String id;

    /**
     * Default severity used before reporting policy is applied.
     */
    @NotNull
    private final Severity defaultSeverity;

    /**
     * Short stable English description of the condition.
     */
    @NotNull
    private final String summary;

    /**
     * Optional reusable structured message template.
     */
    @Nullable
    private final MessageTemplate template;

    /**
     * Stores already validated metadata.
     *
     * @param id the non-blank id
     * @param defaultSeverity the default severity
     * @param summary the non-blank summary
     * @param template the parsed template, or {@code null}
     */
    private CodeSpec(@NotNull final String id, @NotNull final Severity defaultSeverity,
                     @NotNull final String summary, @Nullable final MessageTemplate template) {
        this.id = id;
        this.defaultSeverity = defaultSeverity;
        this.summary = summary;
        this.template = template;
    }

    /**
     * Creates declaration metadata without a message template.
     *
     * <p>The id's wire grammar and code-space membership are intentionally not checked because no space is supplied.
     *
     * @param id the non-blank wire id or identifier
     * @param defaultSeverity the default severity
     * @param summary the non-blank English summary
     * @return a new immutable specification
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code id} or {@code summary} is blank
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static CodeSpec of(@NotNull final String id, @NotNull final Severity defaultSeverity,
                              @NotNull final String summary) {
        return create(id, defaultSeverity, summary, null, false);
    }

    /**
     * Creates declaration metadata with a parsed reusable message template.
     *
     * <p>The id's wire grammar and code-space membership are intentionally not checked because no space is supplied.
     * Template syntax, the 4,096 UTF-16-unit pattern limit and the 16-name limit are enforced by
     * {@link MessageTemplate#of(String)}.
     *
     * @param id the non-blank wire id or identifier
     * @param defaultSeverity the default severity
     * @param summary the non-blank English summary
     * @param pattern the message-template pattern
     * @return a new immutable specification
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code id} or {@code summary} is blank, or {@code pattern} violates the
     *         message-template grammar or limits
     */
    @NotNull
    @Contract(value = "_, _, _, _ -> new", pure = true)
    public static CodeSpec of(@NotNull final String id, @NotNull final Severity defaultSeverity,
                              @NotNull final String summary, @NotNull final String pattern) {
        return create(id, defaultSeverity, summary, pattern, true);
    }

    /**
     * Validates shared factory arguments in declaration order and optionally parses a template.
     *
     * @param id the candidate id
     * @param defaultSeverity the candidate severity
     * @param summary the candidate summary
     * @param pattern the optional template pattern
     * @param patternRequired whether {@code pattern} must be non-null
     * @return a new immutable specification
     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the id or summary is blank, or the template is malformed
     */
    @NotNull
    private static CodeSpec create(@NotNull final String id, @NotNull final Severity defaultSeverity,
                                   @NotNull final String summary, @Nullable final String pattern,
                                   final boolean patternRequired) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(defaultSeverity, "defaultSeverity");
        Objects.requireNonNull(summary, "summary");
        if (patternRequired) {
            Objects.requireNonNull(pattern, "pattern");
        }
        if (id.isBlank()) {
            throw new IllegalArgumentException("diagnostic code id must not be blank");
        }
        if (summary.isBlank()) {
            throw new IllegalArgumentException("diagnostic code summary must not be blank: " + id);
        }
        final MessageTemplate template = pattern == null ? null : MessageTemplate.of(pattern);
        return new CodeSpec(id, defaultSeverity, summary, template);
    }

    /**
     * Returns the stable id supplied by the declaration.
     *
     * @return the non-blank wire id or identifier
     */
    @NotNull
    @Contract(pure = true)
    public String id() {
        return this.id;
    }

    /**
     * Returns the severity used before reporting policy is applied.
     *
     * @return the declared default severity
     */
    @NotNull
    @Contract(pure = true)
    public Severity defaultSeverity() {
        return this.defaultSeverity;
    }

    /**
     * Returns the short stable English description.
     *
     * @return the non-blank summary
     */
    @NotNull
    @Contract(pure = true)
    public String summary() {
        return this.summary;
    }

    /**
     * Returns the reusable structured message template when one was declared.
     *
     * @return the parsed template, or {@code null} when producers supply messages directly
     */
    @Nullable
    @Contract(pure = true)
    public MessageTemplate template() {
        return this.template;
    }

    /**
     * Compares every declaration component structurally.
     *
     * @param other the candidate value
     * @return {@code true} when id, severity, summary and template are equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final CodeSpec spec
                && this.id.equals(spec.id)
                && this.defaultSeverity == spec.defaultSeverity
                && this.summary.equals(spec.summary)
                && Objects.equals(this.template, spec.template));
    }

    /**
     * Combines every declaration component into a structural hash.
     *
     * @return a deterministic value-based hash
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.id, this.defaultSeverity, this.summary, this.template);
    }

    /**
     * Returns a bounded id and severity summary without template contents.
     *
     * @return a string such as {@code CodeSpec[DC0001, ERROR]}
     */
    @NotNull
    @Override
    public String toString() {
        return "CodeSpec[" + this.id + ", " + this.defaultSeverity + "]";
    }
}
