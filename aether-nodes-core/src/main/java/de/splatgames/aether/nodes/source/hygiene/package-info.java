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
 * Provides the hygiene hook that optional hygienic preprocessing plugs into.
 *
 * <p>A syntax context distinguishes identifiers that spell the same but were introduced by different expansions. Core
 * carries the values and the resolution hook; it implements no hygiene algorithm of its own. Without a preprocessor
 * every identifier lives in the same context and resolution is the identity.
 *
 * <p>Every type in the package is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.source.hygiene.Hygiene
 * @see de.splatgames.aether.nodes.source.hygiene.SyntaxContext
 * @see de.splatgames.aether.nodes.source.hygiene.HygieneMode
 */
package de.splatgames.aether.nodes.source.hygiene;
