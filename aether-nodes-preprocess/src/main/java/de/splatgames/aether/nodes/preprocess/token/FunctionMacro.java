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

package de.splatgames.aether.nodes.preprocess.token;

import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.hygiene.HygieneMode;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/**
 * Defines an immutable function-like macro with positional and optional variadic arguments.
 *
 * <p>Named parameters bind in list order. When {@link #variadic()} is true, all arguments after the named parameters,
 * including none, bind to the engine's configured variadic name. The body token kinds and spellings are authoritative;
 * source spans contribute provenance only when live in the current run.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=functionMacroOf :
 * final TokenBuffer bodyTokens = Tokenizer.tokenize(
 *         SourceText.of("<macro>", "left + right"), VOCABULARY, LEXER);
 * final FunctionMacro add = FunctionMacro.of(
 *         "ADD", List.of("left", "right"), false,
 *         TokenSlice.of(bodyTokens, 0, bodyTokens.size() - 1));
 * return add;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe when the body input is immutable. The parameter list is copied before it is
 * validated and exposed as an unmodifiable list.
 *
 * @param name the non-empty exact macro name
 * @param parameters the distinct non-empty named parameters in positional order
 * @param variadic whether trailing arguments bind to the configured variadic name
 * @param body the authoritative replacement-token slice
 * @param definition optional provenance for the complete definition
 * @param hygiene the requested expansion hygiene mode
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ObjectMacro
 */
public record FunctionMacro(@NotNull String name,
        @NotNull @Unmodifiable List<String> parameters,
        boolean variadic,
        @NotNull TokenSlice body,
        @Nullable Span definition,
        @NotNull HygieneMode hygiene) implements MacroDefinition {

    /**
     * Maximum parameter count representable by the compiled form.
     */
    public static final int MAX_PARAMETERS = 65_535;

    /**
     * Copies and validates all components.
     *
     * @param name the non-empty exact macro name
     * @param parameters the distinct non-empty parameter names
     * @param variadic whether trailing arguments are accepted
     * @param body the authoritative replacement body
     * @param definition optional definition provenance
     * @param hygiene the requested hygiene mode
     * @throws NullPointerException if a required component or parameter is {@code null}
     * @throws IllegalArgumentException if a name is empty, a parameter repeats, or the parameter count exceeds 65,535
     */
    public FunctionMacro(@NotNull final String name,
            @NotNull final List<String> parameters,
            final boolean variadic,
            @NotNull final TokenSlice body,
            @Nullable final Span definition,
            @NotNull final HygieneMode hygiene) {
        this.name = Objects.requireNonNull(name, "name");
        if (this.name.isEmpty()) {
            throw new IllegalArgumentException("name must not be empty");
        }
        final List<String> copied = List.copyOf(Objects.requireNonNull(parameters, "parameters"));
        if (copied.size() > MAX_PARAMETERS) {
            throw new IllegalArgumentException("parameters exceed 65535: " + copied.size());
        }
        final HashSet<String> seen = new HashSet<>();
        for (final String parameter : copied) {
            if (parameter.isEmpty()) {
                throw new IllegalArgumentException("parameter must not be empty");
            }
            if (!seen.add(parameter)) {
                throw new IllegalArgumentException("duplicate parameter: " + parameter);
            }
        }
        this.parameters = copied;
        this.variadic = variadic;
        this.body = Objects.requireNonNull(body, "body");
        this.definition = definition;
        this.hygiene = Objects.requireNonNull(hygiene, "hygiene");
    }

    /**
     * Creates a function-like macro without source provenance or hygiene.
     *
     * @param name the non-empty exact macro name
     * @param parameters the distinct non-empty parameter names
     * @param variadic whether trailing arguments are accepted
     * @param body the authoritative replacement-token slice
     * @return a new immutable definition
     * @throws NullPointerException if a required argument or parameter is {@code null}
     * @throws IllegalArgumentException if a name is empty, repeats, or exceeds the parameter limit
     */
    @NotNull
    @Contract(value = "_, _, _, _ -> new", pure = true)
    public static FunctionMacro of(@NotNull final String name,
            @NotNull final List<String> parameters,
            final boolean variadic,
            @NotNull final TokenSlice body) {
        return new FunctionMacro(name, parameters, variadic, body, null, HygieneMode.NONE);
    }

    /**
     * Compares all components while treating hygiene as a stable enum value.
     *
     * @param other the candidate value
     * @return {@code true} when every component agrees
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof FunctionMacro macro
                && this.variadic == macro.variadic
                && this.name.equals(macro.name)
                && this.parameters.equals(macro.parameters)
                && this.body.equals(macro.body)
                && Objects.equals(this.definition, macro.definition)
                && this.hygiene == macro.hygiene;
    }

    /**
     * Hashes all components deterministically, using the hygiene ordinal rather than enum identity.
     *
     * @return the stable component hash
     */
    @Override
    public int hashCode() {
        int result = this.name.hashCode();
        result = 31 * result + this.parameters.hashCode();
        result = 31 * result + Boolean.hashCode(this.variadic);
        result = 31 * result + this.body.hashCode();
        result = 31 * result + Objects.hashCode(this.definition);
        result = 31 * result + this.hygiene.ordinal();
        return result;
    }

    /**
     * Returns a bounded summary without dumping replacement text.
     *
     * @return the name, named-parameter count, variadic flag, and body token count
     */
    @NotNull
    @Override
    public String toString() {
        return "FunctionMacro[" + bounded(this.name) + ", " + this.parameters.size() + " parameters, variadic="
                + this.variadic + ", " + this.body.size() + " body tokens]";
    }

    /**
     * Bounds a displayed name without splitting a surrogate pair.
     *
     * @param value the complete name
     * @return the name or a 64-unit prefix with an ellipsis
     */
    @NotNull
    private static String bounded(@NotNull final String value) {
        if (value.length() <= 64) {
            return value;
        }
        final int end = Character.isHighSurrogate(value.charAt(63)) ? 63 : 64;
        return value.substring(0, end) + "...";
    }
}
