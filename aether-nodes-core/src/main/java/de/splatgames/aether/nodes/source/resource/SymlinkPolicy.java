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

package de.splatgames.aether.nodes.source.resource;

/**
 * Selects how a file-system resolver treats symbolic links below an allowed root.
 *
 * <p>The constant set is closed forever so callers may use exhaustive switches. The policy author explicitly trusts
 * each configured root itself; the constants govern path components beneath those roots.
 *
 * <h2>Thread safety</h2>
 * Enum constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ResourcePolicy#symlinks()
 */
public enum SymlinkPolicy {

    /**
     * Follows symbolic links only when the target's real path remains below an allowed root.
     *
     * <p>A successful resolution identifies the target's real path, not the symbolic-link spelling.
     */
    FOLLOW_WITHIN_ROOTS,

    /**
     * Refuses every symbolic-link component below an allowed root.
     *
     * <p>The configured root itself is trusted because the policy author selected it.
     */
    NEVER_FOLLOW
}
