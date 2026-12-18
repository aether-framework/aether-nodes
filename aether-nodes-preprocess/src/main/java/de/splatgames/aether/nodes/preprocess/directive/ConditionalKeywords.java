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

package de.splatgames.aether.nodes.preprocess.directive;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Defines the exact, case-sensitive names that identify conditional directives.
 *
 * <p>The four basic forms are required. Languages may independently enable any defined-name form by supplying its name;
 * a {@code null} defined-name component disables that form. Names must be non-empty, contain no whitespace, space
 * characters, or ISO controls, and be distinct from every other configured name. The engine's directive recognizer may
 * impose additional syntax rules.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=conditionalKeywords :
 * final ConditionalKeywords keywords = ConditionalKeywords
 *         .of("if", "elseif", "else", "end")
 *         .withDefinedForms("ifdef", "ifndef", null, null);
 * return keywords.names().toString();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. {@link #c()} returns one shared instance.
 *
 * @param ifName the opening expression-condition name
 * @param elifName the subsequent expression-condition name
 * @param elseName the final alternative name
 * @param endifName the group terminator name
 * @param ifdefName the opening defined-name form, or {@code null} when disabled
 * @param ifndefName the opening not-defined-name form, or {@code null} when disabled
 * @param elifdefName the subsequent defined-name form, or {@code null} when disabled
 * @param elifndefName the subsequent not-defined-name form, or {@code null} when disabled
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ConditionEvaluator
 */
public record ConditionalKeywords(@NotNull String ifName,
        @NotNull String elifName,
        @NotNull String elseName,
        @NotNull String endifName,
        @Nullable String ifdefName,
        @Nullable String ifndefName,
        @Nullable String elifdefName,
        @Nullable String elifndefName) {

    /**
     * Stores the shared conventional C-family spelling set.
     */
    private static final ConditionalKeywords C = new ConditionalKeywords(
            "if", "elif", "else", "endif", "ifdef", "ifndef", "elifdef", "elifndef");

    /**
     * Validates required, lexical, and uniqueness constraints for all configured names.
     *
     * @throws NullPointerException if a required name is {@code null}
     * @throws IllegalArgumentException if a configured name is empty, contains a blank or control code point, or
     *         duplicates another configured name
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ConditionalKeywords {
        Objects.requireNonNull(ifName, "ifName");
        Objects.requireNonNull(elifName, "elifName");
        Objects.requireNonNull(elseName, "elseName");
        Objects.requireNonNull(endifName, "endifName");

        final String[] values = {
            ifName, elifName, elseName, endifName, ifdefName, ifndefName, elifdefName, elifndefName
        };
        final String[] components = {
            "ifName", "elifName", "elseName", "endifName", "ifdefName", "ifndefName", "elifdefName", "elifndefName"
        };
        validateNames(values, components);
    }

    /**
     * Creates a keyword set with only the four basic conditional forms enabled.
     *
     * @param ifName the opening expression-condition name
     * @param elifName the subsequent expression-condition name
     * @param elseName the final alternative name
     * @param endifName the group terminator name
     * @return a new keyword set with every defined-name form disabled
     * @throws NullPointerException if a name is {@code null}
     * @throws IllegalArgumentException if a name is empty, contains a blank or control code point, or duplicates
     *         another name
     */
    @NotNull
    @Contract(value = "_, _, _, _ -> new", pure = true)
    public static ConditionalKeywords of(@NotNull final String ifName,
            @NotNull final String elifName,
            @NotNull final String elseName,
            @NotNull final String endifName) {
        return new ConditionalKeywords(ifName, elifName, elseName, endifName, null, null, null, null);
    }

    /**
     * Returns conventional C-family spellings for all eight forms.
     *
     * @return the shared {@code if}, {@code elif}, {@code else}, {@code endif}, {@code ifdef}, {@code ifndef},
     *         {@code elifdef}, and {@code elifndef} keyword set
     */
    @NotNull
    @Contract(pure = true)
    public static ConditionalKeywords c() {
        return C;
    }

    /**
     * Returns a copy with the four defined-name forms replaced.
     *
     * <p>A {@code null} argument disables that form. The four required names are retained unchanged, and every supplied
     * name is validated against all retained and replacement names.
     *
     * @param ifdef the opening defined-name form, or {@code null} when disabled
     * @param ifndef the opening not-defined-name form, or {@code null} when disabled
     * @param elifdef the subsequent defined-name form, or {@code null} when disabled
     * @param elifndef the subsequent not-defined-name form, or {@code null} when disabled
     * @return a new keyword set with the requested defined-name forms
     * @throws IllegalArgumentException if a supplied name is empty, contains a blank or control code point, or
     *         duplicates another configured name
     */
    @NotNull
    @Contract(value = "_, _, _, _ -> new", pure = true)
    public ConditionalKeywords withDefinedForms(@Nullable final String ifdef,
            @Nullable final String ifndef,
            @Nullable final String elifdef,
            @Nullable final String elifndef) {
        return new ConditionalKeywords(
                this.ifName, this.elifName, this.elseName, this.endifName, ifdef, ifndef, elifdef, elifndef);
    }

    /**
     * Returns the configured names in component order, omitting disabled forms.
     *
     * <p>The order is {@code if}, {@code elif}, {@code else}, {@code endif}, {@code ifdef}, {@code ifndef},
     * {@code elifdef}, then {@code elifndef}. The returned list is unmodifiable and may be a shared instance.
     *
     * @return the non-null configured names in component order
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<String> names() {
        final ArrayList<String> names = new ArrayList<>(8);
        names.add(this.ifName);
        names.add(this.elifName);
        names.add(this.elseName);
        names.add(this.endifName);
        addIfConfigured(names, this.ifdefName);
        addIfConfigured(names, this.ifndefName);
        addIfConfigured(names, this.elifdefName);
        addIfConfigured(names, this.elifndefName);
        return List.copyOf(names);
    }

    /**
     * Appends one enabled optional name without admitting {@code null} to the result.
     *
     * @param names the mutable collection under construction
     * @param value the optional configured name
     */
    private static void addIfConfigured(@NotNull final List<String> names, @Nullable final String value) {
        if (value != null) {
            names.add(value);
        }
    }

    /**
     * Validates lexical constraints and pairwise uniqueness in declaration order.
     *
     * @param values the component values in declaration order
     * @param components the matching component names
     * @throws IllegalArgumentException if a configured value is invalid or duplicated
     */
    private static void validateNames(@NotNull final String[] values, @NotNull final String[] components) {
        for (int index = 0; index < values.length; index++) {
            final String value = values[index];
            if (value == null) {
                continue;
            }
            validateName(components[index], value);
            for (int previous = 0; previous < index; previous++) {
                if (value.equals(values[previous])) {
                    throw new IllegalArgumentException(
                            components[index] + " duplicates " + components[previous] + ": " + value);
                }
            }
        }
    }

    /**
     * Rejects names that could cross directive-name or line boundaries.
     *
     * @param component the component name for failures
     * @param value the configured keyword spelling
     * @throws IllegalArgumentException if {@code value} is empty or contains a blank or control code point
     */
    private static void validateName(@NotNull final String component, @NotNull final String value) {
        if (value.isEmpty()) {
            throw new IllegalArgumentException(component + " must not be empty");
        }
        for (int offset = 0; offset < value.length();) {
            final int codePoint = value.codePointAt(offset);
            if (Character.isWhitespace(codePoint)
                    || Character.isSpaceChar(codePoint)
                    || Character.isISOControl(codePoint)) {
                throw new IllegalArgumentException(component + " contains a blank or control code point");
            }
            offset += Character.charCount(codePoint);
        }
    }
}
