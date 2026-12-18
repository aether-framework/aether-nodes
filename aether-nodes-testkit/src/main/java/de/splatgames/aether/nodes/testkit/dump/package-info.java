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
 * Provides deterministic syntax-tree, parse-result, token, diagnostic and parser-trace dumps for language tests.
 *
 * <p>{@link de.splatgames.aether.nodes.testkit.dump.Dumps} delegates core-owned tree, S-expression, token and raw
 * diagnostic formats to their owning APIs, and combines trees with compact diagnostic lines for parse snapshots.
 * {@link de.splatgames.aether.nodes.testkit.dump.TreeDumpOptions} selects range and trivia presentation,
 * {@link de.splatgames.aether.nodes.testkit.dump.DumpText} exposes the shared dump escape vocabulary, and
 * {@link de.splatgames.aether.nodes.testkit.dump.TraceDump} records stable recovery traces.
 *
 * <p>All operations are stateless and thread-safe. A {@link de.splatgames.aether.nodes.testkit.dump.TraceDump}
 * recorder is mutable and confined to its parser's thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.nodes.testkit.dump;
