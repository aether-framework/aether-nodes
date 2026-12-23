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
 * Demonstrates IDE feature providers and a Language Server Protocol process for the configuration example.
 *
 * <p>{@link de.splatgames.aether.nodes.examples.conf.ide.ConfServer} registers diagnostics, highlighting, structure,
 * navigation, formatting, completion, quick fixes, rename and inlay hints against the configuration language's physical
 * and preprocessed views. The server can be exercised in memory or started with
 * {@code java -jar aether-nodes-examples-conf-server.jar --stdio}.
 */
package de.splatgames.aether.nodes.examples.conf.ide;
