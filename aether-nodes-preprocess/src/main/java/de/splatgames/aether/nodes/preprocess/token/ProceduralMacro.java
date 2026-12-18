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

import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.preprocess.MacroResult;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.hygiene.HygieneMode;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.function.BiFunction;

/**
 * Computes token replacement through a language callback.
 *
 * <p>The invocation shape controls token collection. A non-null {@link #introducer()} is required between the name and
 * group for parenthesized or delimited shapes and is ignored for object-like macros. The invocation and emitter are
 * valid only during {@link #expand(MacroInvocation, TokenEmitter)}. A successful {@link MacroResult#expanded()} rescans
 * every emitted token with the remaining input. A {@link MacroResult.Failed} discards emitted tokens and retains the
 * invocation as one error token. Returning {@code null} causes {@link NullPointerException} with message
 * {@code result}; every other callback exception propagates unchanged after engine state is restored. Implementations
 * call {@link TokenEmitter#checkpoint()} in loops proportional to their own work.
 *
 * <h2>Thread safety</h2>
 * The interface imposes no thread-safety requirement. An implementation shared between engines or runs synchronizes its
 * own mutable state. One run invokes callbacks on its caller thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TokenEmitter
 */
public non-sealed interface ProceduralMacro extends MacroDefinition {

    /**
     * Returns the invocation grammar used after the macro name.
     *
     * @return the non-null invocation shape
     */
    @NotNull
    InvocationShape shape();

    /**
     * Returns an optional token required between the macro name and argument group.
     *
     * @return the introducer token kind, or {@code null}; ignored for object-like macros
     */
    @Nullable
    default SyntaxKind introducer() {
        return null;
    }

    /**
     * Returns no source provenance by default.
     *
     * @return {@code null}
     */
    @Nullable
    @Override
    default Span definition() {
        return null;
    }

    /**
     * Returns no hygiene by default.
     *
     * @return {@link HygieneMode#NONE}
     */
    @NotNull
    @Override
    default HygieneMode hygiene() {
        return HygieneMode.NONE;
    }

    /**
     * Computes one replacement through callback-scoped views.
     *
     * @param invocation the collected invocation valid only for this callback
     * @param out the emitter valid only for this callback
     * @return a non-null expansion or already-reported failure
     */
    @ApiStatus.OverrideOnly
    @NotNull
    MacroResult expand(@NotNull final MacroInvocation invocation, @NotNull final TokenEmitter out);

    /**
     * Creates an object-like procedural macro backed by a two-argument function.
     *
     * <p>The result has no definition provenance or hygiene. Its bounded string form never exposes the function's
     * hidden runtime class name. Equality remains identity-based.
     *
     * @param name the non-empty exact macro name
     * @param body the callback invoked by the engine
     * @return a new object-like procedural macro
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code name} is empty
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    static ProceduralMacro objectLike(@NotNull final String name,
            @NotNull final BiFunction<? super MacroInvocation, ? super TokenEmitter, ? extends MacroResult> body) {
        Objects.requireNonNull(name, "name");
        if (name.isEmpty()) {
            throw new IllegalArgumentException("name must not be empty");
        }
        final BiFunction<? super MacroInvocation, ? super TokenEmitter, ? extends MacroResult> checked =
                Objects.requireNonNull(body, "body");
        return new ProceduralMacro() {
            /**
             * Returns the captured factory name.
             *
             * @return the non-empty macro name
             */
            @NotNull
            @Override
            public String name() {
                return name;
            }

            /**
             * Selects object-like invocation.
             *
             * @return {@link InvocationShape#OBJECT_LIKE}
             */
            @NotNull
            @Override
            public InvocationShape shape() {
                return InvocationShape.OBJECT_LIKE;
            }

            /**
             * Delegates one expansion to the captured function.
             *
             * @param invocation the callback-scoped invocation
             * @param out the callback-scoped emitter
             * @return the function's result
             */
            @NotNull
            @Override
            public MacroResult expand(@NotNull final MacroInvocation invocation,
                    @NotNull final TokenEmitter out) {
                return checked.apply(invocation, out);
            }

            /**
             * Returns a bounded summary without the callback class name.
             *
             * @return the macro-name summary
             */
            @NotNull
            @Override
            public String toString() {
                return "ProceduralMacro[" + bounded(name) + ']';
            }
        };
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
