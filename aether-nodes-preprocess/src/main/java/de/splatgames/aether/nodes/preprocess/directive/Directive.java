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

import org.jetbrains.annotations.NotNull;

/**
 * Handles one registered directive encountered in an active conditional region.
 *
 * <p>An engine invokes a handler only when the directive name has a registered handler and its region is active. The
 * supplied context is valid only during the call; using it afterwards is undefined, and an engine may reject such use
 * with {@link IllegalStateException}. A handler reports input problems through
 * {@link DirectiveContext#diagnostics()} and returns {@link DirectiveOutcome.Failed} carrying the proof. Returning
 * {@code null} is a contract violation and the
 * engine throws {@link NullPointerException}. Exceptions thrown by a handler propagate from the engine's run operation.
 *
 * <p>The directive line itself does not reach output unless the outcome emits a source span or synthesized text. Each
 * executed handler counts as one step against the engine's preprocessing limits.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=directiveHandler :
 * final Directive<DirectiveContext> echo = (context, line) -> {
 *     if (line.argument().length() == 0) {
 *         final ErrorReported proof = context.diagnostics().error(
 *                 line.nameSpan(), "echo needs text");
 *         return new DirectiveOutcome.Failed(proof);
 *     }
 *     return new DirectiveOutcome.EmitCopy(line.argument());
 * };
 * return echo;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * The interface imposes no thread-safety requirement. Engines invoke a run's handlers on that run's session thread; an
 * implementation shared across runs must synchronize its own mutable state.
 *
 * @param <C> the engine-specific directive context type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DirectiveOutcome
 */
@FunctionalInterface
public interface Directive<C extends DirectiveContext> {

    /**
     * Handles one active directive line.
     *
     * @param context the callback-scoped engine context
     * @param line the recognized directive line
     * @return a non-null instruction for how the engine continues
     */
    @NotNull
    DirectiveOutcome handle(@NotNull final C context, @NotNull final DirectiveLine line);
}
