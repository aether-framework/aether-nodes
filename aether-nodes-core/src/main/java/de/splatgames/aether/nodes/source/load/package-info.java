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
 * Provides strict decoding of bytes into source text.
 *
 * <p>A loader carries the policy and nothing else: which charset to decode with, what to do with a byte-order mark,
 * and whether malformed input is rejected or replaced. Loading returns a result rather than throwing, and a failed
 * result names the exact byte offset of the first problem, so a caller can report it against the bytes it holds.
 *
 * <p>Nothing here guesses. A charset is given, never detected from content, and a mark is only ever used to confirm
 * or refine the charset the caller named.
 *
 * <p>Every type in the package is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.source.load.SourceLoader
 * @see de.splatgames.aether.nodes.source.load.LoadResult
 * @see de.splatgames.aether.nodes.source.load.LoadProblem
 */
package de.splatgames.aether.nodes.source.load;
