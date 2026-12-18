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
 * Validates decoded WebAssembly modules against the WebAssembly 3.0 type and module rules.
 *
 * <p>Binary grammar, section ordering and encoding-level feature gates belong to the decoder. Validation checks the
 * decoded type system, index spaces, constant expressions, instruction typing and module-level invariants.
 */
package de.splatgames.aether.nodes.wasm.validate;
