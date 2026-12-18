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

import de.splatgames.aether.nodes.kit.config.value.ConfigValue;
import org.jetbrains.annotations.NotNull;

/**
 * Checks one known configuration value against an application-defined value contract.
 *
 * <h2>Implementing</h2>
 * {@link #describe()} supplies one-line text for generic mismatch diagnostics.
 * {@link #check(ConfigValue, CheckContext)}
 * returns whether the value is valid and reports specific problems through its callback-scoped context. Returning
 * {@code false} guarantees an error: if the implementation emitted none, validation adds {@code AN1042}. Returning
 * {@code true} does not discard diagnostics that the implementation emitted.
 *
 * <p>The framework never calls {@code check} with an
 * {@link de.splatgames.aether.nodes.kit.config.value.UnknownValue} or
 * {@link de.splatgames.aether.nodes.kit.config.value.DeferredValue}. Such values are accepted without a type check and
 * may produce informational diagnostic {@code AN1045} according to {@link ValidationOptions#unknownValues()}.
 * Implementations may compose checks through {@link CheckContext#checkNested(ValueType, ConfigValue, String,
 * de.splatgames.aether.nodes.source.Span)}. Exceptions from either method propagate unchanged from validation.
 *
 * <p>A custom composite type can report its outer mismatch and validate nested values with precise path text.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=configValueType :
 * final ValueType pairOfStrings = new ValueType() {
 *     @Override
 *     @NotNull
 *     public String describe() {
 *         return "pair of strings";
 *     }
 *
 *     @Override
 *     public boolean check(@NotNull final ConfigValue value,
 *             @NotNull final CheckContext context
 *     ) {
 *         if (!(value instanceof final ListValue list) || list.elements().size() != 2) {
 *             context.typeMismatch(describe(), value);
 *             return false;
 *         }
 *         boolean valid = true;
 *         for (int index = 0; index < list.elements().size(); index++) {
 *             final ListValue.Element element = list.elements().get(index);
 *             valid &= context.checkNested(
 *                     ValueTypes.string(), element.value(),
 *                     context.pathText() + "[" + index + "]", element.site());
 *         }
 *         return valid;
 *     }
 * };
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Implementations must be immutable, deterministic, and safe for concurrent validation calls. A context is confined to
 * one synchronous {@code check} invocation and must not be retained. Implementations supplied to schema objects are not
 * copied.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ValueTypes
 * @see CheckContext
 */
public interface ValueType {

    /**
     * Returns the one-line description used in mismatch messages and composed type descriptions.
     *
     * <p>The result must be non-null, deterministic, and contain no line terminator. The framework calls it during
     * schema construction and while reporting mismatches.
     *
     * @return the non-empty one-line value contract description
     */
    @NotNull
    String describe();

    /**
     * Checks a known value and reports specific violations through the active context.
     *
     * @param value a known value that is neither unknown nor deferred
     * @param context the callback-scoped reporting and composition context
     * @return {@code true} when the value satisfies the type, otherwise {@code false}
     * @throws NullPointerException if {@code value} or {@code context} is {@code null} when called directly
     * @throws RuntimeException when an implementation intentionally aborts; validation propagates it unchanged
     */
    boolean check(@NotNull final ConfigValue value, @NotNull final CheckContext context);
}
