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
 * Selects whether a parser records replayable syntax events or computes values without a tree.
 *
 * <p>The constant set is closed forever so callers may use exhaustive switches. Event mode allocates markers and an
 * event buffer. Value mode keeps the same grammar cursor operations but uses shared inert markers and returns an empty
 * event stream; diagnostics are still collected and emitted.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=valueModeParse :
 * final ParseOptions options = ParseOptions.defaults().withTreeMode(TreeMode.NONE);
 * final Parser parser = Parser.create(tokens, options, Diagnostics.create());
 * int identifiers = 0;
 * while (!parser.atEof()) {
 *     if (parser.at(kind(TinyKind.IDENT))) {
 *         identifiers++;
 *         parser.bump();
 *     } else if (!parser.eat(kind(TinyKind.PLUS))) {
 *         parser.bump();
 *     }
 * }
 * parser.finish();
 * return identifiers;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Enum constants are immutable and safe to share between parser runs and threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ParseOptions#withTreeMode(TreeMode)
 */
public enum TreeMode {

    /**
     * Records marker, token and error events for later replay.
     */
    EVENTS,

    /**
     * Disables event recording for value-returning grammars.
     */
    NONE
}
