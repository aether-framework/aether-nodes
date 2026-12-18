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

package de.splatgames.aether.nodes.parse;

/**
 * Classifies whether a parse is complete, needs more input, is invalid or contains no significant input.
 *
 * <p>The constant set is closed forever so applications may use exhaustive switches. A read-eval-print loop can use
 * {@link #INCOMPLETE} to request another line and distinguish it from input that is already invalid.
 *
 * <h2>Usage</h2>
 * The closed set supports an exhaustive read-eval-print-loop decision:
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=inputStatusRepl :
 * return switch (result.status()) {
 *     case COMPLETE -> "evaluate";
 *     case INCOMPLETE -> "read another line";
 *     case INVALID -> "show diagnostics";
 *     case EMPTY -> "show prompt";
 * };
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Classification</h2>
 * {@link #COMPLETE} and {@link #EMPTY} contain no submitted error or bug diagnostic. Empty input has no significant
 * token before EOF. {@link #INCOMPLETE} is not aborted and every error is at end of input: a parser error at EOF
 * other than {@code AN0202}, or a lexer diagnostic attached to an unterminated token ending at the input end. Lexer
 * attachment
 * can be established only for {@link de.splatgames.aether.nodes.lex.TokenBuffer}; diagnostics from another
 * {@link de.splatgames.aether.nodes.lex.TokenInput} make the result {@link #INVALID}. Every other shape is invalid.
 *
 * <h2>Thread safety</h2>
 * Constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ParseResult#status()
 */
public enum InputStatus {

    /**
     * The parse has significant input and no error or bug diagnostic.
     */
    COMPLETE,

    /**
     * Every error lies at the current end of a non-aborted input.
     */
    INCOMPLETE,

    /**
     * The parse was aborted or has an error away from the input end.
     */
    INVALID,

    /**
     * The input has no significant token before EOF and no error or bug diagnostic.
     */
    EMPTY
}
