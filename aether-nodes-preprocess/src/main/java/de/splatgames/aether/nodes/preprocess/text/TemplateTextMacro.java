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

package de.splatgames.aether.nodes.preprocess.text;

import de.splatgames.aether.nodes.preprocess.text.internal.TextNames;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Defines an immutable text template with positional arguments named by parameter references in its body.
 *
 * <p>The body text is authoritative. During expansion, a parameter reference formed with the engine's opening and
 * closing substitution delimiters and no argument list is replaced by the raw trimmed invocation argument. The complete
 * result is rescanned for macros. A body span contributes definition provenance only when its unit is live in the run's
 * source map and spells the complete body exactly; otherwise the body is synthesized at the invocation site. This rule
 * makes one table safe to share across source-map lineages.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=templateTextMacro :
 * final TemplateTextMacro name = TemplateTextMacro.of("NAME", "Ada");
 * final TemplateTextMacro wrap = TemplateTextMacro.of(
 *         "wrap", List.of("value"), "<${value}>");
 * final TextMacroTable predefined = TextMacroTable.of(List.of(name, wrap));
 * return predefined;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Parameters are copied defensively and returned as an unmodifiable list.
 *
 * @param name the valid case-sensitive macro name
 * @param parameters the distinct valid parameter names in positional order
 * @param body the authoritative template body text
 * @param bodySpan the optional exact body span used only for provenance
 * @param definition the optional whole defining directive line used only for provenance
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TextMacroTable
 */
public record TemplateTextMacro(@NotNull String name,
        @NotNull @Unmodifiable List<String> parameters,
        @NotNull String body,
        @Nullable Span bodySpan,
        @Nullable Span definition) implements TextMacro {

    /**
     * Creates and validates an immutable template.
     *
     * @param name the valid case-sensitive macro name
     * @param parameters the distinct valid parameter names in positional order
     * @param body the authoritative template body text
     * @param bodySpan the optional exact body span used only for provenance
     * @param definition the optional whole defining directive line used only for provenance
     * @throws NullPointerException if {@code name}, {@code parameters}, {@code body}, or a parameter is {@code null}
     * @throws IllegalArgumentException if a name is invalid, a parameter repeats, or the body span length differs from
     *         the body length
     */
    public TemplateTextMacro(@NotNull final String name,
            @NotNull final List<String> parameters,
            @NotNull final String body,
            @Nullable final Span bodySpan,
            @Nullable final Span definition) {
        this.name = TextNames.requireMacroName("name", name);
        final List<String> copied = List.copyOf(Objects.requireNonNull(parameters, "parameters"));
        final Set<String> seen = new HashSet<>();
        for (final String parameter : copied) {
            TextNames.requireMacroName("parameter", parameter);
            if (!seen.add(parameter)) {
                throw new IllegalArgumentException("duplicate parameter: " + parameter);
            }
        }
        this.parameters = copied;
        this.body = Objects.requireNonNull(body, "body");
        if (bodySpan != null && bodySpan.length() != body.length()) {
            throw new IllegalArgumentException(
                    "bodySpan length " + bodySpan.length() + " differs from body length " + body.length());
        }
        this.bodySpan = bodySpan;
        this.definition = definition;
    }

    /**
     * Creates a parameterless template without source provenance.
     *
     * @param name the valid macro name
     * @param body the authoritative body text
     * @return a new parameterless template
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code name} is invalid
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static TemplateTextMacro of(@NotNull final String name, @NotNull final String body) {
        return new TemplateTextMacro(name, List.of(), body, null, null);
    }

    /**
     * Creates a parameterized template without source provenance.
     *
     * @param name the valid macro name
     * @param parameters the distinct parameter names in positional order
     * @param body the authoritative body text
     * @return a new template
     * @throws NullPointerException if an argument or parameter is {@code null}
     * @throws IllegalArgumentException if a name is invalid or a parameter repeats
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static TemplateTextMacro of(@NotNull final String name,
            @NotNull final List<String> parameters,
            @NotNull final String body) {
        return new TemplateTextMacro(name, parameters, body, null, null);
    }

    /**
     * Returns a bounded summary without dumping the template body.
     *
     * @return the macro name, parameter names, and body length
     */
    @NotNull
    @Override
    public String toString() {
        final StringBuilder result = new StringBuilder("TemplateTextMacro[name=")
                .append(truncateName(this.name))
                .append(", parameters=[");
        final int shown = Math.min(this.parameters.size(), 16);
        for (int index = 0; index < shown; index++) {
            if (index > 0) {
                result.append(", ");
            }
            result.append(truncateName(this.parameters.get(index)));
        }
        if (shown < this.parameters.size()) {
            result.append(", ...");
        }
        return result.append("], body=").append(this.body.length()).append(" chars]").toString();
    }

    /**
     * Bounds one displayed macro name.
     *
     * @param value the complete validated ASCII name
     * @return the value or a 64-unit prefix plus an ellipsis
     */
    @NotNull
    private static String truncateName(@NotNull final String value) {
        return value.length() <= 64 ? value : value.substring(0, 64) + "...";
    }
}
