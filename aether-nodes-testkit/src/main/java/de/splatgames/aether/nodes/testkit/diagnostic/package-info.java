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
 * Verifies diagnostics in tests without depending on a test runner.
 *
 * <p>The package parses expectations from annotated source and fixtures, compares deterministic renderer snapshots and
 * golden files, applies non-conflicting suggested fixes to in-memory source, checks diagnostic invariants and verifies
 * permanent diagnostic-code reservations. Code lock files conventionally live at
 * {@code src/test/resources/aether-codes/<space-key>/<EnumSimpleName>.codes}.
 *
 * <p>Process-wide golden assertions use {@code aether.expect} or {@code AETHER_EXPECT} to select verify, update or
 * strict behavior. Diagnostic renderer snapshots keep verify mode read-only, so only explicit update mode can create
 * or rewrite their files. Utilities are immutable or stateless and thread-safe; update-mode writes for one resolved
 * path are serialized within a JVM.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.nodes.testkit.diagnostic;
