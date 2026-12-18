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

package de.splatgames.aether.nodes.driver.build;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;

/**
 * Compiles one source unit against a driver-owned job context.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=unitCompiler :
 * final UnitCompiler<Void> compiler = context -> {
 *     final de.splatgames.aether.nodes.driver.output.OutputPath output =
 *             de.splatgames.aether.nodes.driver.output.OutputPath.of(context.unitId().path() + ".txt");
 *     context.outputs().writeString(output, context.source().text().asString());
 *     context.artifact(output, de.splatgames.aether.nodes.driver.output.OutputKind.SOURCE);
 *     return UnitResult.none();
 * };
 * return compiler;
 * }
 * <!-- @formatter:on -->
 *
 * <p>Language errors are emitted to {@link UnitContext#diagnostics()} and the method returns normally. Reporting any
 * error fails the unit, discards its interface, and prevents its job outputs from committing. A
 * {@code FatalDiagnosticException} created by that collector is an ordinary reported failure. Throwing another value,
 * returning {@code null}, or throwing {@code CancelledException} without active cancellation is an internal compiler
 * error reported as {@code AN1113} and {@code AN0850}. Heap exhaustion reports {@code AN0861}; stack exhaustion reports
 * {@code AN0862}.
 *
 * <p>The driver may call one instance concurrently for different jobs. Implementations are thread-safe.
 *
 * @param <I> language-specific interface type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see UnitContext
 * @see UnitResult
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface UnitCompiler<I> {

    /**
     * Compiles the active unit and optionally returns its dependent-facing interface.
     *
     * @param context active job context, valid only for this call
     * @return non-null unit result
     * @throws Exception if compiler infrastructure fails unexpectedly; the driver converts it to diagnostics
     */
    @Blocking
    @NotNull
    UnitResult<I> compile(@NotNull final UnitContext<I> context) throws Exception;
}
