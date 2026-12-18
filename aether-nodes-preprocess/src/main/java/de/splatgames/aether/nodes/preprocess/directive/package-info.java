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
 * Defines directive handlers, conditional evaluation, and include access for preprocessing engines.
 *
 * <p>Engines recognize their own directive syntax and call handlers only in active conditional regions. Inactive text
 * is scanned solely for configured conditional keywords: it is not evaluated, substituted, included, or reported as an
 * unknown directive. Conditional groups remain local to the source unit that contains their opener.
 *
 * <p>Directive value types are immutable and thread-safe. Handler, evaluator, context, state, and service
 * implementations state their own thread-safety and lifecycle guarantees; engine-provided contexts and services are
 * valid only during the callback that receives them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.nodes.preprocess.directive;
