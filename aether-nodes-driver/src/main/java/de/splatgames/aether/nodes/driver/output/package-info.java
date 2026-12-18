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
 * Provides portable output paths, target factories, transactional targets, deterministic archives, and stale-output
 * cleanup.
 *
 * <p>Output paths use forward slashes and remain independent of a host file system. A target buffers each job's
 * transaction, rejects duplicate and case-folded collisions, and publishes accepted bytes to memory, a directory, or
 * a reproducible JAR. Directory targets journal publication and use versioned manifests so explicit cleanup never
 * removes an unrecorded file. Value types are immutable and thread-safe; each target serializes its own state changes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.nodes.driver.output;
