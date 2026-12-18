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

import de.splatgames.aether.nodes.preprocess.MacroResult;
import de.splatgames.aether.nodes.preprocess.text.internal.TextNames;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.function.BiFunction;

/**
 * Computes a text expansion through a callback supplied by a language.
 *
 * <p>The engine paints {@link #name()} for the duration of the call, so a nested attempt to expand the same name
 * remains
 * verbatim. The invocation and emitter are callback-scoped and reject later use. A successful
 * {@link MacroResult#expanded()} rescans all emitted text. A {@link MacroResult.Failed} discards emitted text and keeps
 * the invocation verbatim. Returning {@code null} throws {@link NullPointerException} with message {@code result}; any
 * other callback exception propagates unchanged. Implementations call {@link TextEmitter#checkpoint()} inside loops
 * proportional to their own work.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=proceduralTextMacro :
 * final ProceduralTextMacro upper = ProceduralTextMacro.of("upper", (invocation, out) -> {
 *     if (invocation.arguments().size() != 1) {
 *         final ErrorReported proof = invocation.context().diagnostics().error(
 *                 invocation.callSite(), "upper expects one argument");
 *         return new MacroResult.Failed(proof);
 *     }
 *     out.checkpoint();
 *     out.text(invocation.argumentText(0).toUpperCase(Locale.ROOT));
 *     return MacroResult.expanded();
 * });
 * return upper;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * The interface imposes no thread-safety requirement. An implementation shared by engines or runs synchronizes its own
 * mutable state. One run invokes callbacks on its caller thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TextEmitter
 */
public non-sealed interface ProceduralTextMacro extends TextMacro {

    /**
     * Computes one expansion through the callback-scoped invocation and emitter.
     *
     * @param invocation the exact invocation view, valid only for this call
     * @param out the output emitter, valid only for this call
     * @return a non-null success or already-reported failure result
     */
    @ApiStatus.OverrideOnly
    @NotNull
    MacroResult expand(@NotNull final TextInvocation invocation, @NotNull final TextEmitter out);

    /**
     * Creates a programmatic macro backed by a two-argument function.
     *
     * <p>The result has no definition span. Its string form names only the macro and never exposes the function's
     * hidden runtime class name.
     *
     * @param name the valid case-sensitive macro name
     * @param expander the callback invoked by the engine
     * @return a new procedural macro
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code name} is invalid
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    static ProceduralTextMacro of(@NotNull final String name,
            @NotNull final BiFunction<? super TextInvocation, ? super TextEmitter, ? extends MacroResult> expander) {
        final String checkedName = TextNames.requireMacroName("name", name);
        final BiFunction<? super TextInvocation, ? super TextEmitter, ? extends MacroResult> checkedExpander =
                Objects.requireNonNull(expander, "expander");
        return new ProceduralTextMacro() {
            /**
             * Returns the validated captured name.
             *
             * @return the factory name
             */
            @NotNull
            @Override
            public String name() {
                return checkedName;
            }

            /**
             * Returns no source definition for a programmatic macro.
             *
             * @return always {@code null}
             */
            @Nullable
            @Override
            public Span definition() {
                return null;
            }

            /**
             * Delegates one expansion to the captured function.
             *
             * @param invocation the callback invocation
             * @param out the callback emitter
             * @return the function result
             */
            @NotNull
            @Override
            public MacroResult expand(@NotNull final TextInvocation invocation,
                    @NotNull final TextEmitter out) {
                return checkedExpander.apply(invocation, out);
            }

            /**
             * Returns a stable bounded form without the callback class name.
             *
             * @return the macro name summary
             */
            @NotNull
            @Override
            public String toString() {
                return "ProceduralTextMacro[" + truncateName(checkedName) + ']';
            }
        };
    }

    /**
     * Bounds one displayed macro name without splitting a surrogate pair.
     *
     * @param value the complete validated name
     * @return the value or a 64-unit prefix plus an ellipsis
     */
    @NotNull
    private static String truncateName(@NotNull final String value) {
        if (value.length() <= 64) {
            return value;
        }
        int end = 64;
        if (Character.isHighSurrogate(value.charAt(end - 1))) {
            end--;
        }
        return value.substring(0, end) + "...";
    }
}
