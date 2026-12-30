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
 * Defines a protocol-independent analysis host, virtual file system and source-edit values for language tooling.
 *
 * <p>Offsets are zero-based UTF-16 positions in immutable file snapshots. A host serializes workspace writes while
 * analyses open an incremental-engine snapshot only for each computing call. Writes cancel computations on older
 * revisions; values already returned remain valid. Language providers receive tracked state through a bounded-lifetime
 * feature context and emit ordinary Aether diagnostics, which the host maps back to stable file ids and ranges.
 * Highlighting and structure requests expose protocol-independent tokens, folds, symbols, selection chains and links.
 * Navigation values and providers live in {@link de.splatgames.aether.nodes.ide.navigation}; client formatting options
 * and its provider live in {@link de.splatgames.aether.nodes.ide.format}. Quick fixes and code actions live in
 * {@link de.splatgames.aether.nodes.ide.assist}.
 *
 * <p>Hosts are thread-safe and own their query executor and source-map lineage. Analysis handles and returned values
 * are immutable and thread-safe. Builders and provider contexts are confined to one thread.
 */
package de.splatgames.aether.nodes.ide;
