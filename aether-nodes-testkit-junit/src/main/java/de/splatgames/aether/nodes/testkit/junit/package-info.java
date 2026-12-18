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
 * Adapts runner-agnostic Aether Nodes test trees to JUnit Jupiter 6 dynamic tests.
 *
 * <p>The package publishes {@link de.splatgames.aether.nodes.testkit.junit.AetherDynamicTests} as its sole entry point.
 * JUnit Jupiter 6 must be present on the test class path when the adapter is used; the runner-agnostic testkit does not
 * require JUnit. Conversion preserves the process-wide expectation mode selected by the testkit.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.nodes.testkit.junit;
