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
import de.splatgames.aether.nodes.kit.config.ConfigPath;
import de.splatgames.aether.nodes.kit.config.ResolvedEntry;
import de.splatgames.aether.nodes.kit.config.value.ConfigValue;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Exposes one callback-scoped schema check location, collector, and nested-check operation.
 *
 * <p>The normalized {@link #path()} and {@link #entry()} always identify the top-level resolved entry being validated.
 * {@link #pathText()} and {@link #valueSpan()} identify the current nested value and may therefore refer to a list
 * index or a key inside a table value. {@link #diagnostics()} is the validation run's fork of the caller collector.
 *
 * <p>{@link #typeMismatch(String, ConfigValue)} emits {@code AN1042}. It uses the current value span as its primary
 * anchor and notes when the resolved winner came from the schema-defaults layer. Composite implementations use
 * {@link #checkNested(ValueType, ConfigValue, String, Span)} so unknown-value policy, cancellation, fallback mismatch
 * reporting, and context lifecycle apply consistently.
 *
 * <h2>Lifecycle and thread safety</h2>
 * A context is confined to the synchronous {@link ValueType#check(ConfigValue, CheckContext)} call that received it.
 * Every method throws {@link IllegalStateException} after that call returns. Implementations must not retain a
 * context or use it from another thread. Validation itself remains safe to invoke concurrently because each run creates
 * fresh
 * contexts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ValueType
 */
@ApiStatus.NonExtendable
public interface CheckContext {

    /**
     * Returns the normalized resolved-entry path.
     *
     * @return the top-level entry path
     * @throws IllegalStateException if the receiving check invocation has returned
     */
    @NotNull
    ConfigPath path();

    /**
     * Returns the current nested path as shown in diagnostics.
     *
     * <p>List indexes use brackets and table-value keys use the quoting rules of {@link ConfigPath}; for example,
     * {@code servers[2].host} and {@code server."a.b"}.
     *
     * @return the non-empty current diagnostic path text
     * @throws IllegalStateException if the receiving check invocation has returned
     */
    @NotNull
    String pathText();

    /**
     * Returns the top-level resolved entry whose value is being checked.
     *
     * @return the immutable resolved entry
     * @throws IllegalStateException if the receiving check invocation has returned
     */
    @NotNull
    ResolvedEntry entry();

    /**
     * Returns the validation run's child diagnostic collector.
     *
     * @return the open collector while the callback is active
     * @throws IllegalStateException if the receiving check invocation has returned
     */
    @NotNull
    Diagnostics diagnostics();

    /**
     * Returns the best source span for the current value.
     *
     * @return the element or table-entry span, winner value site, winner site, or {@code null}
     * @throws IllegalStateException if the receiving check invocation has returned
     */
    @Nullable
    Span valueSpan();

    /**
     * Emits the standard wrong-type diagnostic for the current nested value.
     *
     * @param expected the one-line expected-type description
     * @param found the known value that failed the check
     * @return the proof returned for diagnostic {@code AN1042}
     * @throws NullPointerException if {@code expected} or {@code found} is {@code null}
     * @throws IllegalStateException if the receiving check invocation has returned
     */
    @NotNull
    ErrorReported typeMismatch(@NotNull final String expected, @NotNull final ConfigValue found);

    /**
     * Runs another type through the validation framework at a caller-supplied nested path and span.
     *
     * <p>Unknown and deferred values are accepted according to validation options. If the nested type returns
     * {@code false} without reporting an error, the framework emits {@code AN1042}. The supplied span is used only as
     * an existing source anchor and is never adjusted.
     *
     * @param type the nested value type
     * @param value the nested value
     * @param pathText the non-empty path text used in messages
     * @param valueSpan the nested value span, or {@code null}
     * @return the nested type's validity result, or {@code true} for an unavailable value
     * @throws NullPointerException if {@code type}, {@code value}, or {@code pathText} is {@code null}
     * @throws IllegalStateException if the receiving check invocation has returned
     * @throws de.splatgames.aether.nodes.control.CancelledException if cooperative cancellation is observed
     */
    boolean checkNested(@NotNull final ValueType type,
            @NotNull final ConfigValue value,
            @NotNull final String pathText,
            @Nullable final Span valueSpan
    );
}
