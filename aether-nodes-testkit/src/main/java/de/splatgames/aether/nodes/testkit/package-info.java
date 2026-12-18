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
 * Supplies runner-agnostic assertions and test descriptions for language implementations.
 *
 * <p>Inline snapshots keep short expectations beside a test, golden files hold larger expected output, and unified
 * diffs make mismatches inspectable. {@link de.splatgames.aether.nodes.testkit.TestNode} describes test trees without
 * coupling them to a particular runner. Snapshot writes are controlled by the {@code aether.expect} system property or
 * the {@code AETHER_EXPECT} environment variable.
 *
 * <p>The immutable value types are thread-safe. Snapshot updates serialize writes to each source or golden path within
 * one JVM; callers must arrange that only one JVM updates a given file at a time.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.nodes.testkit;
