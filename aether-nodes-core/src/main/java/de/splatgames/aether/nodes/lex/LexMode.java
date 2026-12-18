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

package de.splatgames.aether.nodes.lex;

import org.jetbrains.annotations.ApiStatus;

/**
 * Marks one immutable value frame in a restartable lexer-mode stack.
 *
 * <p>An implementation must be a record whose components have structural, stable {@link Object#equals(Object)} and
 * {@link Object#hashCode()} behavior. Components must not be arrays. {@link ModeStack#of(LexMode)},
 * {@link ModeStack#push(LexMode)} and {@link ModeStack#replaceTop(LexMode)} reject non-record implementations. Frames
 * are small values added for mode changes such as entering an interpolated string, never one value per character.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=lexModes :
 * record Interpolation(int braceDepth) implements LexMode { }
 * final ModeStack base = ModeStack.of(new Interpolation(0));
 * final ModeStack nested = base.push(new Interpolation(1));
 * final ModeStack restored = nested.pop();
 * final ModeTable modes = ModeTable.create(base);
 * final int state = modes.intern(nested);
 * return List.of(restored.equals(base), state, modes.stack(state).top());
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Implementations must be immutable and thread-safe because stacks and mode tables are shared across completed token
 * buffers and incremental operations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModeStack
 */
@ApiStatus.OverrideOnly
public interface LexMode {
}
