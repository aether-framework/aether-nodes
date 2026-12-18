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
 * Decodes untrusted WebAssembly 3.0 binaries into immutable, offset-preserving models.
 *
 * <p>Malformed input is represented by diagnostics rather than exceptions. The decoder is iterative, applies explicit
 * resource limits and retains binary offsets for validation, inspection and deterministic canonical re-encoding.
 */
package de.splatgames.aether.nodes.wasm.decode;
