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
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Declares the stable identity and default policy of one language or framework diagnostic.
 *
 * <p>A language normally implements the SPI with one enum per {@link CodeSpace}. {@link #id()} is the wire form and
 * every implementation returns that id from {@link Object#toString()}. Retired constants remain declared forever but
 * cannot be used to build a new diagnostic. A lint code has a non-null {@link #lint()} and declares
 * {@link Severity#WARNING} as its default severity.
 *
 * <h2>Initialization</h2>
 * Enum constants initialize before their enum's static fields. An enum constructor therefore stores only immutable
 * code metadata and never dereferences its static code-space field. {@link #space()} may safely return that field after
 * class initialization.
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
 * <h2>Compatibility and thread safety</h2>
 * Implementations are immutable and thread-safe. New SPI members are introduced only as default methods.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CodeSpace#declare(String, Severity, String)
 * @see CodeDeclaration
 */
public interface DiagnosticCode {

    /**
     * Returns the stable case-sensitive wire id.
     *
     * @return an id accepted by {@link #space()}
     */
    @NotNull
    @Contract(pure = true)
    String id();

    /**
     * Returns the space that owns the id.
     *
     * @return the immutable owning code space
     */
    @NotNull
    @Contract(pure = true)
    CodeSpace space();

    /**
     * Returns the severity used when a caller does not override policy.
     *
     * @return the declared default severity
     */
    @NotNull
    @Contract(pure = true)
    Severity defaultSeverity();

    /**
     * Returns a short stable description of the condition.
     *
     * @return a non-blank English summary
     */
    @NotNull
    @Contract(pure = true)
    String summary();

    /**
     * Returns a reusable structured headline template when the declaration has one.
     *
     * @return the template, or {@code null} when messages are supplied by producers
     */
    @Nullable
    @Contract(pure = true)
    default MessageTemplate template() {
        return null;
    }

    /**
     * Returns configurable lint metadata when the code represents a lint.
     *
     * @return lint metadata, or {@code null} for a non-lint code
     */
    @Nullable
    @Contract(pure = true)
    default LintInfo lint() {
        return null;
    }

    /**
     * Reports whether the id remains reserved but must no longer be emitted.
     *
     * @return {@code false} unless an implementation explicitly retires the code
     */
    @Contract(pure = true)
    default boolean retired() {
        return false;
    }
}
