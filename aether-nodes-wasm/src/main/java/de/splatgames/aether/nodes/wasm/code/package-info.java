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
 * Provides checked WebAssembly instruction builders, labels, locals and catch clauses for exception handling.
 *
 * <p>Builder interfaces are produced by a module builder and cannot be implemented by callers. Labels and locals are
 * symbolic identities valid only in the function body that created them. Experimental members cover checked aggregate
 * construction, access, mutation, bulk operations, reference casts and {@code i31} operations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.nodes.wasm.code;
