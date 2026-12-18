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
 * Provides typed closure code, structured statement completions and constant-stack trampolines for interpreters.
 *
 * <p>A language resolves lexical names through {@link de.splatgames.aether.nodes.runtime.frame.SlotScope}, then
 * compiles expressions and statements into the typed runtime code interfaces. Object, long, double and boolean
 * expressions avoid a universal boxed value path. Statement code propagates normal, break, continue and return
 * completions; loop labels travel through the activation frame's completion-label register.
 *
 * <p>Pre-test loops charge one step per condition evaluation, including the final false test. Post-test loops charge
 * one step per body execution. Other {@link de.splatgames.aether.nodes.runtime.code.Codes} composites add no steps
 * beyond those charged by their children. A trampoline charges once per deferred bounce and uses a constant Java stack.
 *
 * <p>Composite closure nesting itself uses Java calls and consumes stack in proportion to guest code nesting. Deep or
 * untrusted evaluation belongs behind {@code Evaluator}. Factory products are immutable and shareable when their child
 * code is shareable; activation frames and execution contexts remain confined to one evaluation thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.runtime.code.Codes
 * @see de.splatgames.aether.nodes.runtime.code.Trampoline
 * @see de.splatgames.aether.nodes.runtime.frame.Frame
 */
package de.splatgames.aether.nodes.runtime.code;
