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
 * Writes, reads and explains compiler-driver diagnostic reports and build events.
 *
 * <p>The package provides streaming JSON Lines output, SARIF logs, replay of persisted diagnostic records, stable
 * source-unit numbering, build-event records and detailed diagnostic-code explanations. Writers retain caller
 * ownership of their destinations and document their individual lifecycle and threading contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.nodes.driver.report;
