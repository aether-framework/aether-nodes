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
 * Provides strict, allocation-light decoders for literal text already delimited by a lexer.
 *
 * <p>Integer and floating-point decoders accept ASCII digits only, avoiding the signs, whitespace, suffixes and
 * non-ASCII digits accepted by some JDK conversion methods. Reported offsets are absolute UTF-16 indices into the input
 * string. Result hierarchies and problem enums are closed forever so callers can use exhaustive switches. Values and
 * decoders provided by the package are immutable or stateless and thread-safe. Caller-provided
 * {@link EscapeProblemSink} implementations provide any synchronization required by their own state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.lex.literal.IntegerLiterals
 * @see de.splatgames.aether.nodes.lex.literal.FloatLiterals
 * @see de.splatgames.aether.nodes.lex.literal.Escapes
 */
package de.splatgames.aether.nodes.lex.literal;
