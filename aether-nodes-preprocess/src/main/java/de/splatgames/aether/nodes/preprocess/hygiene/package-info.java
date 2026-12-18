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
 * Derives hygienic syntax contexts from source locations and normalizes them for language-defined namespaces.
 *
 * <p>The package is an optional preprocessing layer. A {@link de.splatgames.aether.nodes.source.SourceOrigin.Expanded}
 * unit contributes marks according to each segment's provenance role and the expansion's hygiene mode. Languages may
 * use {@link de.splatgames.aether.nodes.preprocess.hygiene.HygienePolicy} as the core
 * {@link de.splatgames.aether.nodes.source.hygiene.Hygiene} hook or supply another policy.
 *
 * <p>The implementation does not perform item-context adjustment: a name declared inside a definition-site expansion
 * is not reachable from outside that expansion. A call-site expansion mode is appropriate when such a declaration must
 * enter its caller's namespace.
 *
 * <p>Public types in the package are experimental. Value types and policies are immutable and thread-safe;
 * {@link de.splatgames.aether.nodes.preprocess.hygiene.HygieneTable} is a thread-safe interning cache.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@org.jetbrains.annotations.ApiStatus.Experimental
package de.splatgames.aether.nodes.preprocess.hygiene;
