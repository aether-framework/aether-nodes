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
 * Provides source text and the conversion between offsets and line-column positions.
 *
 * <p>Offsets are UTF-16 code-unit indices, ranges are half-open, and API line and column values are zero-based. User
 * interfaces normally render lines and columns after adding one. Lines recognize LF, CRLF and lone CR terminators;
 * other Unicode line separators remain content. Alternative column units are computed on demand rather than stored in
 * positions, so a position stays two integers whatever unit a caller later asks for.
 *
 * <p>The types here name no source unit and no lineage: they describe text in isolation. Locating text inside a unit
 * is {@link de.splatgames.aether.nodes.source.Span}, one package up.
 *
 * <p>Every type in the package is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.source.text.SourceText
 * @see de.splatgames.aether.nodes.source.text.LineMap
 * @see de.splatgames.aether.nodes.source.text.TextRange
 */
package de.splatgames.aether.nodes.source.text;
