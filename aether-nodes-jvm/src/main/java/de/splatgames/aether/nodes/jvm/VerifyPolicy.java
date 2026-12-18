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

package de.splatgames.aether.nodes.jvm;

/**
 * Selects whether the JDK verifier checks every emitted class.
 *
 * <p>The default is {@link #NEVER}; size and class-file structural checks still run under that policy. {@link #ALWAYS}
 * asks the JDK class-file verifier to inspect the complete generated class before it is returned. Verification requires
 * a class-file major version of at least 50; {@link JvmEmitter.Builder#build()} rejects an incompatible configuration.
 *
 * <p>Additional policies may be added in later releases, so a switch over the enum requires a {@code default} branch
 * when it must remain source-compatible. Constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JvmEmitter.Builder#verify(VerifyPolicy)
 */
public enum VerifyPolicy {

    /**
     * Skips whole-class verification after structural and size checks.
     */
    NEVER,

    /**
     * Runs the JDK verifier on every generated class before returning it.
     */
    ALWAYS
}
