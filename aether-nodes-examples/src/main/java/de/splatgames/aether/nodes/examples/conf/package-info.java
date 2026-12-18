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
 * Demonstrates an end-to-end resilient configuration language with preprocessing, typed syntax views, formatting,
 * layered configuration and schema validation.
 *
 * <p>The language accepts section headers, key/value entries, comments and physical directive lines. Names use an
 * ASCII identifier extended with dots and hyphens; values occupy the rest of a physical line after {@code =}, with
 * surrounding horizontal blanks removed. {@link de.splatgames.aether.nodes.examples.conf.ConfCheck} expands includes,
 * macros and
 * conditionals before parsing and checking. {@link de.splatgames.aether.nodes.examples.conf.ConfFormatter} parses the
 * physical source and preserves comments and directive meaning.
 *
 * <p>The command-line example runs as
 * {@code java -cp ... de.splatgames.aether.nodes.examples.conf.ConfCheck check app.conf}.
 */
package de.splatgames.aether.nodes.examples.conf;
