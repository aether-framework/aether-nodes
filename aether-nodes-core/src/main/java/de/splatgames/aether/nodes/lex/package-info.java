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
 * Provides hand-written lexer callbacks, bounded drivers, lossless token storage and restartable mode values.
 *
 * <p>Offsets are zero-based UTF-16 code-unit indices local to one source unit. A {@link Lexer} scans through a
 * thread-confined {@link LexContext}; {@link RuleLexer} assembles common rules for simpler languages without replacing
 * that callback model. {@link Tokenizer} enforces progress, coverage, limits and contract policy while producing an
 * immutable {@link TokenBuffer} or a pull-based {@link TokenStream}. Optional state and lookahead columns
 * record the information needed to restart lexing without making incremental resynchronization a core behavior.
 *
 * <p>Completed buffers, options, code declarations and mode stacks are immutable and thread-safe. Cursors, streams and
 * builders are mutable values confined to one thread. Strict, allocation-conscious literal decoding is available in
 * {@link de.splatgames.aether.nodes.lex.literal}.
 */
package de.splatgames.aether.nodes.lex;
