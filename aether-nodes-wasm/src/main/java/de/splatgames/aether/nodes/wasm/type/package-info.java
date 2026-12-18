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
 * Provides WebAssembly value, heap, reference, function, aggregate, memory, table and global types.
 *
 * <p>Values preserve syntactically well-formed declarations without applying context-dependent semantic validation.
 * Their bounded string forms use WebAssembly text notation. Recursion-group builders assign canonical identities and
 * check function, structure and array subtyping when composites enter a module.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.nodes.wasm.type;
