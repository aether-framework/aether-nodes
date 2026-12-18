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
 * Implements the build engine behind the compiler-driver facade.
 *
 * <p>The package plans unit graphs, schedules bounded platform-thread jobs, joins diagnostics and outputs in plan
 * order, and verifies or records content-addressed cache entries. Its public types exist only for the driver facade in
 * the same
 * artifact and are not supported extension points.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@org.jetbrains.annotations.ApiStatus.Internal
package de.splatgames.aether.nodes.driver.build.internal;
