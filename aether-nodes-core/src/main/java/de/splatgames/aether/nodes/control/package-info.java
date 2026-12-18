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
 * Provides cooperative cancellation, work budgets and the stackless exceptions that abort cooperative work.
 *
 * <p>Long-running operations poll a {@link de.splatgames.aether.nodes.control.Cancellation}. A
 * {@link de.splatgames.aether.nodes.control.CancellationSource} requests cancellation and can be linked to a parent;
 * linked sources should be closed when their registration is no longer needed. A
 * {@link de.splatgames.aether.nodes.control.Budget} meters steps, nesting depth, size and elapsed time, and keeps its
 * first exhaustion sticky. Both mechanisms abort by throwing a
 * {@link de.splatgames.aether.nodes.control.ControlException} subtype for an API boundary to convert into a result.
 *
 * <p>A boundary converts cooperative aborts through
 * {@link de.splatgames.aether.nodes.control.Outcome#capture(
 * de.splatgames.aether.nodes.diagnostic.report.Diagnostics, java.util.function.Supplier)}. Budget exhaustion also
 * emits a {@link de.splatgames.aether.nodes.control.ControlCodes} diagnostic, while cancellation emits none.
 *
 * <p>Cancellation tokens and sources are thread-safe. Budgets and their builders are confined to one thread at a time;
 * immutable budget limits and control exceptions may be shared.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.control.Cancellation
 * @see de.splatgames.aether.nodes.control.Budget
 * @see de.splatgames.aether.nodes.control.Outcome
 */
package de.splatgames.aether.nodes.control;
