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
 * Demonstrates a compiled language with functions, local bindings and wrapping 64-bit arithmetic.
 *
 * <p>The tiny language compiles straight-line functions to WebAssembly, C or a native executable. {@link
 * de.splatgames.aether.nodes.examples.tiny.SsaLoop} and {@link
 * de.splatgames.aether.nodes.examples.tiny.WasmFromStructure} demonstrate SSA construction and structured control-flow
 * emission that the source language deliberately omits.
 */
package de.splatgames.aether.nodes.examples.tiny;
