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

package de.splatgames.aether.nodes.examples.calc;

import de.splatgames.aether.nodes.driver.CompilerDriver;
import de.splatgames.aether.nodes.driver.DriverMain;
import de.splatgames.aether.nodes.driver.build.UnitContext;
import de.splatgames.aether.nodes.driver.build.UnitResult;
import de.splatgames.aether.nodes.driver.output.OutputKind;
import de.splatgames.aether.nodes.driver.output.OutputPath;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Builds a level-one compiler driver for independent calculator source files.
 *
 * <p>Each {@code .calc} input is parsed and interpreted under {@link CalcInterpreter#LIMITS}. A successful unit writes
 * one {@code .txt} resource containing the decimal value and a line feed. Malformed units contribute diagnostics and no
 * output. Driver output remains transactional and follows the ordinary command-line conventions.
 *
 * <h2>Thread safety</h2>
 * Each {@link #driver()} call returns a new immutable, thread-safe driver. Unit compilation owns no shared mutable
 * state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CalcInterpreter
 * @see CompilerDriver
 */
public final class CalcCli {

    /**
     * Prevents construction of the command container.
     */
    private CalcCli() {
    }

    // @formatter:off
    // @start region="calcCliDriver"
    /**
     * Creates the calculator compiler driver.
     *
     * @return new immutable driver for {@code .calc} files
     */
    @NotNull
    public static CompilerDriver driver() {
        return CompilerDriver.simple("calc", "1.0.0")
                .sourceExtension(".calc")
                .anchor(CalcCli.class)
                .compileEach(CalcCli::compile)
                .build();
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="calcCliCompile"
    /**
     * Compiles one source unit to a decimal text resource when evaluation succeeds.
     *
     * @param context active unit compilation context
     * @return empty interface result
     * @throws NullPointerException if {@code context} is {@code null}
     */
    @NotNull
    private static UnitResult<Void> compile(@NotNull final UnitContext<Void> context) {
        Objects.requireNonNull(context, "context");
        final String value = CalcInterpreter.evaluateToText(
                context.source(),
                context.diagnostics(),
                context.cancellation());
        if (value != null) {
            final OutputPath output = OutputPath.of(context.unitId()).withExtension(".txt");
            context.outputs().writeString(output, value + "\n");
            context.artifact(output, OutputKind.RESOURCE);
        }
        return UnitResult.none();
    }
    // @end
    // @formatter:on

    // @formatter:off
    // @start region="calcCliMain"
    /**
     * Runs the calculator compiler command and terminates with the driver status.
     *
     * @param args driver command-line arguments
     * @throws NullPointerException if {@code args} is {@code null}
     */
    public static void main(@NotNull final String[] args) {
        Objects.requireNonNull(args, "args");
        DriverMain.exit(driver(), args);
    }
    // @end
    // @formatter:on
}
