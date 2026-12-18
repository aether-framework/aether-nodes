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
 * Connects logical-line processing with the core lexer through joined and lossless routes.
 *
 * <p>The lossless route uses {@link de.splatgames.aether.nodes.kit.lines.lexing.LineLexing} from a hand-written lexer
 * over the physical source unit, retaining continuation markers as trivia in physical coordinates. The joined route
 * builds a {@link de.splatgames.aether.nodes.kit.lines.lexing.LogicalText}, registers its transformed text as a source
 * unit and tokenizes that unit while preserving mappings back to the physical source.
 *
 * <p>The declared value types are immutable and thread-safe, and the static scanning operations hold no state.
 */
package de.splatgames.aether.nodes.kit.lines.lexing;
