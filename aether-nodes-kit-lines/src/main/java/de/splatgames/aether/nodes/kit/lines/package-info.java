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
 * Reads physical source into logical lines and classifies them through a level-one line-format facade.
 *
 * <p>{@link de.splatgames.aether.nodes.kit.lines.LineFormat} combines continuation, comment, section and entry syntax,
 * logical-line limits and structured diagnostics. Eager reads return immutable classified-line lists; cancellable reads
 * use {@link de.splatgames.aether.nodes.kit.lines.LineReadResult} to preserve the completed prefix and completion
 * state. {@link de.splatgames.aether.nodes.kit.lines.LogicalLineReader} remains available for streaming and explicit
 * offset-map handling. Package {@code de.splatgames.aether.nodes.kit.lines.lexing} connects those logical lines to
 * joined and lossless core-lexer routes.
 *
 * <p>Formats, results, logical lines and continuation strategies are immutable and thread-safe. A streaming reader is
 * confined to the thread that consumes it.
 */
package de.splatgames.aether.nodes.kit.lines;
