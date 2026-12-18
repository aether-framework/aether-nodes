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

package de.splatgames.aether.nodes.kit.config.schema;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.diagnostic.report.Speculation;
import de.splatgames.aether.nodes.kit.config.ConfigPath;
import de.splatgames.aether.nodes.kit.config.ResolvedEntry;
import de.splatgames.aether.nodes.kit.config.value.ConfigValue;
import de.splatgames.aether.nodes.kit.config.value.TableValue;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Implements one synchronous value-type callback context and invalidates it when the callback returns.
 *
 * <p>Labels may use an inherited or fallback span. Composite types pass their own element or table-entry span when
 * available, or retain the enclosing value span when no more specific source location exists.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ValidationContext implements CheckContext {

    /**
     * Owning validation run.
     */
    @NotNull
    private final SchemaValidator validator;

    /**
     * Top-level resolved entry.
     */
    @NotNull
    private final ResolvedEntry entry;

    /**
     * Current nested diagnostic path.
     */
    @NotNull
    private final String pathText;

    /**
     * Current best value label span, or {@code null}.
     */
    @Nullable
    private final Span valueSpan;

    /**
     * Whether the value span covers this exact value rather than an enclosing fallback.
     */
    private final boolean valueSpanTrusted;

    /**
     * Whether the receiving callback has returned.
     */
    private boolean closed;

    /**
     * Creates one active callback context.
     *
     * @param validator owning validation run
     * @param entry top-level resolved entry
     * @param pathText current diagnostic path
     * @param valueSpan current value span, or {@code null}
     * @param valueSpanTrusted whether the span covers exactly this value's source spelling
     */
    ValidationContext(@NotNull final SchemaValidator validator,
            @NotNull final ResolvedEntry entry,
            @NotNull final String pathText,
            @Nullable final Span valueSpan,
            final boolean valueSpanTrusted
    ) {
        this.validator = validator;
        this.entry = entry;
        this.pathText = pathText;
        this.valueSpan = valueSpan;
        this.valueSpanTrusted = valueSpanTrusted;
    }

    /**
     * Returns and validates a framework-created context.
     *
     * @param context candidate context
     * @return the active internal context
     * @throws IllegalArgumentException if the context was not created by a configuration schema
     * @throws IllegalStateException if its callback has returned
     */
    @NotNull
    static ValidationContext from(@NotNull final CheckContext context) {
        if (!(context instanceof final ValidationContext internal)) {
            throw new IllegalArgumentException("CheckContext was not created by ConfigSchema");
        }
        internal.requireOpen();
        return internal;
    }

    /**
     * Returns the normalized top-level entry path while active.
     *
     * @return the entry path
     * @throws IllegalStateException after callback return
     */
    @Override
    @NotNull
    public ConfigPath path() {
        this.requireOpen();
        return this.entry.path();
    }

    /**
     * Returns the nested diagnostic path while active.
     *
     * @return current path text
     * @throws IllegalStateException after callback return
     */
    @Override
    @NotNull
    public String pathText() {
        this.requireOpen();
        return this.pathText;
    }

    /**
     * Returns the top-level entry while active.
     *
     * @return resolved entry
     * @throws IllegalStateException after callback return
     */
    @Override
    @NotNull
    public ResolvedEntry entry() {
        this.requireOpen();
        return this.entry;
    }

    /**
     * Returns the validation fork while active.
     *
     * @return active diagnostic collector
     * @throws IllegalStateException after callback return
     */
    @Override
    @NotNull
    public Diagnostics diagnostics() {
        this.requireOpen();
        return this.validator.diagnostics();
    }

    /**
     * Returns the best current value span while active.
     *
     * @return current span, or {@code null}
     * @throws IllegalStateException after callback return
     */
    @Override
    @Nullable
    public Span valueSpan() {
        this.requireOpen();
        return this.valueSpan;
    }

    /**
     * Reports whether the current value span is safe for a source replacement edit.
     *
     * @return {@code true} when the span covers this exact value
     * @throws IllegalStateException after callback return
     */
    boolean valueSpanTrusted() {
        this.requireOpen();
        return this.valueSpanTrusted;
    }

    /**
     * Emits the standard type mismatch through the owning validator.
     *
     * @param expected expected value description
     * @param found value that failed
     * @return the emitted error proof
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException after callback return
     */
    @Override
    @NotNull
    public ErrorReported typeMismatch(@NotNull final String expected, @NotNull final ConfigValue found) {
        this.requireOpen();
        Objects.requireNonNull(expected, "expected");
        Objects.requireNonNull(found, "found");
        return this.validator.typeMismatch(this, expected, found.typeName());
    }

    /**
     * Runs a nested check at the supplied source location.
     *
     * @param type nested type
     * @param value nested value
     * @param nestedPathText nested diagnostic path
     * @param nestedValueSpan nested span, or {@code null}
     * @return nested validity
     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalStateException after callback return
     */
    @Override
    public boolean checkNested(@NotNull final ValueType type,
            @NotNull final ConfigValue value,
            @NotNull final String nestedPathText,
            @Nullable final Span nestedValueSpan
    ) {
        this.requireOpen();
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(nestedPathText, "pathText");
        return this.checkNested(type, value, nestedPathText, nestedValueSpan, nestedValueSpan != null);
    }

    /**
     * Runs a nested check with explicit source-edit trust for framework-owned value containers.
     *
     * @param type nested type
     * @param value nested value
     * @param nestedPathText nested diagnostic path
     * @param nestedValueSpan nested span, or {@code null}
     * @param nestedValueSpanTrusted whether the span covers exactly the nested value
     * @return nested validity
     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalStateException after callback return
     */
    boolean checkNested(@NotNull final ValueType type,
            @NotNull final ConfigValue value,
            @NotNull final String nestedPathText,
            @Nullable final Span nestedValueSpan,
            final boolean nestedValueSpanTrusted
    ) {
        this.requireOpen();
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(nestedPathText, "pathText");
        return this.validator.checkNested(
                type, value, this.entry, nestedPathText, nestedValueSpan, nestedValueSpanTrusted);
    }

    /**
     * Runs an any-of alternative in its existing fresh speculation frame.
     *
     * @param type alternative type
     * @param value candidate value
     * @param nestedPathText diagnostic path
     * @param nestedValueSpan value span, or {@code null}
     * @param speculation alternative frame
     * @return alternative validity
     */
    boolean checkAlternative(@NotNull final ValueType type,
            @NotNull final ConfigValue value,
            @NotNull final String nestedPathText,
            @Nullable final Span nestedValueSpan,
            @NotNull final Speculation speculation
    ) {
        this.requireOpen();
        return this.validator.checkNestedInSpeculation(
                type, value, this.entry, nestedPathText, nestedValueSpan, this.valueSpanTrusted, speculation);
    }

    /**
     * Emits one integer range violation at the current location.
     *
     * @param value actual integer
     * @param minimum inclusive minimum
     * @param maximum inclusive maximum
     */
    void outOfRange(final long value, final long minimum, final long maximum) {
        this.requireOpen();
        this.validator.outOfRange(this, value, minimum, maximum);
    }

    /**
     * Emits one finite-choice violation and its textual help.
     *
     * @param value rejected string
     * @param choices original choices
     */
    void notAChoice(@NotNull final String value,
            @NotNull final List<String> choices
    ) {
        this.requireOpen();
        this.validator.notAChoice(this, value, choices);
    }

    /**
     * Emits one list-size violation at the current location.
     *
     * @param count actual element count
     * @param minimum inclusive minimum
     * @param maximum inclusive maximum
     */
    void listSize(final int count, final int minimum, final int maximum) {
        this.requireOpen();
        this.validator.listSize(this, count, minimum, maximum);
    }

    /**
     * Validates one table value through the owning iterative table walk.
     *
     * @param value table value
     * @param schema nested table schema
     * @return whether no effective validation error remains
     */
    boolean checkTable(@NotNull final TableValue value, @NotNull final TableSchema schema) {
        this.requireOpen();
        return this.validator.checkTableValue(this, value, schema);
    }

    /**
     * Ends the callback lifetime idempotently.
     */
    void close() {
        this.closed = true;
    }

    /**
     * Rejects every operation after callback return.
     *
     * @throws IllegalStateException if closed
     */
    private void requireOpen() {
        if (this.closed) {
            throw new IllegalStateException("CheckContext is no longer active");
        }
    }
}
