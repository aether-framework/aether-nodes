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
 * Provides deterministic lexical slot allocation and mutable activation frames for closure-compiled interpreters.
 *
 * <p>A {@link de.splatgames.aether.nodes.runtime.frame.SlotScope} distinguishes blocks from nested functions. Blocks
 * share their function's {@link de.splatgames.aether.nodes.runtime.frame.FrameLayout}; nested functions receive a new
 * layout and cross one display-chain level. Slot numbers increase in declaration order and are never reused. Resolving
 * a non-local declaration marks its slot as captured before the declaring layout is sealed.
 *
 * <p>Each layout supports 65,536 object slots and 65,536 primitive slots, and a lexical chain supports 65,535 nested
 * function levels below its root. Resolution and frame-parent traversal are iterative. A sealed layout is immutable and
 * thread-safe; scopes, frames and cells are mutable and confined to one compiling or evaluating thread.
 *
 * <p>The companion {@code de.splatgames.aether.nodes.runtime.code} package builds executable typed closure code over
 * these frames.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.runtime.frame.VariableRef
 * @see de.splatgames.aether.nodes.runtime.frame.Frame
 */
package de.splatgames.aether.nodes.runtime.frame;
