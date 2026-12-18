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
 * Implements ad hoc declarations while preserving value equality across equivalent space keys.
 *
 * <p>Summary and severity do not participate in equality. A registry rejects duplicate space keys before values from
 * distinct spaces can become ambiguous.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DeclaredCode implements DiagnosticCode {

    /**
     * Owning space identity returned by the SPI.
     */
    @NotNull
    private final CodeSpace space;

    /**
     * Stable wire id.
     */
    @NotNull
    private final String id;

    /**
     * Default severity supplied at declaration time.
     */
    @NotNull
    private final Severity defaultSeverity;

    /**
     * Short description supplied at declaration time.
     */
    @NotNull
    private final String summary;

    /**
     * Optional parsed message template supplied at declaration time.
     */
    @Nullable
    private final MessageTemplate template;

    /**
     * Creates an already validated declaration.
     *
     * @param space the owning space
     * @param id the accepted id
     * @param defaultSeverity the default severity
     * @param summary the non-blank summary
     * @param template the optional parsed message template
     * @throws NullPointerException if {@code space}, {@code id}, {@code defaultSeverity} or {@code summary} is
     *         {@code null}
     */
    DeclaredCode(@NotNull final CodeSpace space, @NotNull final String id,
                 @NotNull final Severity defaultSeverity, @NotNull final String summary,
                 @Nullable final MessageTemplate template) {
        this.space = Objects.requireNonNull(space, "space");
        this.id = Objects.requireNonNull(id, "id");
        this.defaultSeverity = Objects.requireNonNull(defaultSeverity, "defaultSeverity");
        this.summary = Objects.requireNonNull(summary, "summary");
        this.template = template;
    }

    /**
     * Returns the stable accepted id.
     *
     * @return the declaration's wire id
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String id() {
        return this.id;
    }

    /**
     * Returns the exact space object that created the declaration.
     *
     * @return the owning space
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public CodeSpace space() {
        return this.space;
    }

    /**
     * Returns the declared default severity.
     *
     * @return the declaration's severity
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public Severity defaultSeverity() {
        return this.defaultSeverity;
    }

    /**
     * Returns the declared short description.
     *
     * @return the declaration's summary
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String summary() {
        return this.summary;
    }

    /**
     * Returns the parsed message template supplied at declaration time.
     *
     * @return the reusable template, or {@code null} when none was declared
     */
    @Nullable
    @Override
    @Contract(pure = true)
    public MessageTemplate template() {
        return this.template;
    }

    /**
     * Compares ad hoc codes by space key and wire id.
     *
     * @param other the candidate value
     * @return {@code true} for a declaration with equal key and id
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final DeclaredCode declared
                && this.space.key().equals(declared.space.key()) && this.id.equals(declared.id));
    }

    /**
     * Combines the stable space key and wire id without identity state.
     *
     * @return a deterministic structural hash
     */
    @Override
    public int hashCode() {
        return 31 * this.space.key().hashCode() + this.id.hashCode();
    }

    /**
     * Returns the wire id required by the diagnostic-code contract.
     *
     * @return the same value as {@link #id()}
     */
    @NotNull
    @Override
    public String toString() {
        return this.id;
    }
}
