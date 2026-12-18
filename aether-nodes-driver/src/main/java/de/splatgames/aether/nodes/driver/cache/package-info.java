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
 * Provides content-addressed build caches, immutable cache values, and deterministic compiler action keys.
 *
 * <p>Digest, action-key, policy, entry, write, and statistics values are immutable and thread-safe. A key writer is a
 * single-use mutable encoder confined to one thread. Cache implementations accept concurrent job access, while
 * factories and key contributors let an integration select storage and add deterministic key material.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.nodes.driver.cache;
