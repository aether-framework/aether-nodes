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

package de.splatgames.aether.nodes.diagnostic.message;

import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import java.util.Locale;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Supplies an experimental localized pattern for an English message template.
 *
 * <p>The returned pattern must parse under the same grammar and contain exactly the template's distinct placeholder
 * names. A message silently ignores an invalid pattern and a {@code null} result. Implementations must not throw; an
 * exception nevertheless propagates to the caller because localization is an embedding hook, not malformed input.
 *
 * <h2>Thread safety</h2>
 * Implementations define their own thread-safety policy. Calls run synchronously on the rendering thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Message#appendTo(MessageStyler, MessageLocalizer, Locale)
 */
@FunctionalInterface
@ApiStatus.Experimental
@ApiStatus.OverrideOnly
public interface MessageLocalizer {

    /**
     * Finds an alternative pattern for a template and locale.
     *
     * @param template the English template
     * @param code the diagnostic code when known, or {@code null} at message level
     * @param locale the requested locale
     * @return a localized pattern, or {@code null} to retain English
     * @throws NullPointerException if {@code template} or {@code locale} is {@code null}
     */
    @Nullable
    String localize(@NotNull final MessageTemplate template, @Nullable final DiagnosticCode code,
                    @NotNull final Locale locale);
}
