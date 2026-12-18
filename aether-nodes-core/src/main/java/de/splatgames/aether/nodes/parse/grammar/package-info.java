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
 * Provides reusable building blocks for grammars layered on the event parser.
 *
 * <p>The package contains grammar-rule contracts, a recursive-descent foundation with enum-typed helpers, immutable
 * operator tables and iterative Pratt expression parsing, together with callbacks for direct value evaluation. All of
 * them drive the same resilient parser cursor, so markers, recovery scopes, nesting guards, cancellation and
 * diagnostics behave alike whether a grammar is written by hand or assembled from an operator table, and a grammar may
 * move between the two styles without changing how it reports errors.
 *
 * <p>Grammar objects are mutable only through their wrapped parser and are confined to the parser's thread for the
 * duration of one parse. Operator tables are immutable once built and may be shared.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.parse.grammar.ParserBase
 * @see de.splatgames.aether.nodes.parse.grammar.OperatorTable
 * @see de.splatgames.aether.nodes.parse.grammar.Pratt
 * @see de.splatgames.aether.nodes.parse.Parser
 */
package de.splatgames.aether.nodes.parse.grammar;
