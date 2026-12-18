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

/**
 * Provides cooperative execution limits, guest call stacks, evaluation aborts and statistics for interpreters.
 *
 * <h2>Evaluation</h2>
 * A language creates one {@link de.splatgames.aether.nodes.runtime.ExecutionContext} per evaluation, charges work with
 * its step, allocation and output methods, and brackets guest calls with call-site entries. An
 * {@link de.splatgames.aether.nodes.runtime.EvaluationAbort} crosses guest-language catch constructs and is converted
 * to a diagnostic at the language API boundary. Experimental execution observation is available through
 * {@link de.splatgames.aether.nodes.runtime.debug.ExecutionHooks}.
 *
 * <h2>Evaluators</h2>
 * {@link de.splatgames.aether.nodes.runtime.Evaluator} owns configurable evaluation threads and lifecycle;
 * {@link de.splatgames.aether.nodes.runtime.Evaluations} supplies the JVM-wide default for simple use. Every run
 * returns an exhaustive {@link de.splatgames.aether.nodes.runtime.EvaluationResult} that preserves its value, abort,
 * host failure or abandoned-thread state.
 *
 * <h2>Environments and frames</h2>
 * {@link de.splatgames.aether.nodes.runtime.Environment} provides ordered name-keyed lexical scopes for introductory or
 * direct interpreters. Languages that resolve names while compiling use
 * {@link de.splatgames.aether.nodes.runtime.frame.SlotScope}, activation
 * {@link de.splatgames.aether.nodes.runtime.frame.Frame} instances and typed closures from
 * {@link de.splatgames.aether.nodes.runtime.code.Codes}.
 *
 * <h2>Thread safety</h2>
 * Immutable limit, trace, guest-stack-frame and abort values are thread-safe. Environments, activation frames and cells
 * are confined to one evaluation thread. An execution context is also confined except for its thread-safe cancellation
 * request; it may move between threads across a happens-before edge after its former owner stops using it.
 *
 * <h2>Trust model</h2>
 * In-JVM limits are cooperative: they bound guest work only where an implementation charges the context. A pool
 * thread's stack and the unresponsive grace bound only cooperative code; they cannot safely terminate a host call or
 * provide a hard heap-memory bound. Hostile programs belong in a separately isolated process.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.runtime.capability.CapabilitySet
 */
package de.splatgames.aether.nodes.runtime;
