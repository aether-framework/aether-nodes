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
 * Defines token-tree matchers and transcribers for macro-rules-style preprocessing.
 *
 * <p>Languages construct matcher and transcriber records from their own definition syntax. Pattern macros then match
 * invocation token trees, capture language-defined fragments, and emit tokens through the token preprocessor with
 * definition and argument provenance.
 *
 * <p>The API is experimental. Immutable values and built macros are thread-safe; builders are confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@org.jetbrains.annotations.ApiStatus.Experimental
package de.splatgames.aether.nodes.preprocess.pattern;
