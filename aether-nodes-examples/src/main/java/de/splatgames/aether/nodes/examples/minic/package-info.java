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
 * Demonstrates a compact C-like front end with token directives, hygienic and pattern macros, a lossless concrete
 * syntax tree, scope-graph name resolution and expansion-aware rename mapping.
 *
 * <p>The example preprocesses source units into a shared assembly, parses that assembly, derives syntax contexts from
 * provenance and resolves names over module, function and block scopes. It intentionally exposes both C-compatible
 * capture and mixed-site hygiene so callers can compare their binding and rename behaviour.
 */
package de.splatgames.aether.nodes.examples.minic;
