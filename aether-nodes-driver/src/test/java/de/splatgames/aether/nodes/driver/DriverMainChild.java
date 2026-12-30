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

package de.splatgames.aether.nodes.driver;

import de.splatgames.aether.nodes.driver.build.UnitResult;
import de.splatgames.aether.nodes.driver.input.InputScanner;
import de.splatgames.aether.nodes.driver.output.OutputKind;
import de.splatgames.aether.nodes.driver.output.OutputPath;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.locks.LockSupport;

/**
 * Runs process-boundary scenarios for {@link DriverMainTest} in an isolated JVM.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DriverMainChild {

    /**
     * Prevents construction of the child entry-point holder.
     */
    private DriverMainChild() {
    }

    /**
     * Runs a failing build, a fatal driver failure, a cancellation-blocked build, or a shutdown-hook registration
     * scenario.
     *
     * @param args mode followed by a marker path for {@code block}
     * @throws IOException if the block marker cannot be written
     */
    public static void main(@NotNull final String @NotNull [] args) throws IOException {
        if (args.length == 1 && "fail".equals(args[0])) {
            DriverMain.exit(FacadeFixtures.driver(), new String[] {"-o", "out", "src"});
            return;
        }
        if (args.length == 2 && "block".equals(args[0])) {
            final Path marker = Path.of(args[1]);
            DriverMain.exit(FacadeFixtures.driver(context -> {
                final OutputPath output = OutputPath.of(context.unitId().path() + ".out");
                context.outputs().writeString(output, "unfinished\n");
                context.artifact(output, OutputKind.SOURCE);
                Files.writeString(marker, "ready\n");
                final long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
                while (System.nanoTime() - deadline < 0L) {
                    context.cancellation().checkCancelled();
                    LockSupport.parkNanos(Duration.ofMillis(1).toNanos());
                }
                throw new IllegalStateException("child cancellation deadline expired");
            }), new String[] {"-o", "out", "src"});
            return;
        }
        if (args.length == 1 && "fatal".equals(args[0])) {
            DriverMain.exit(CompilerDriver.builder(FacadeFixtures.IDENTITY)
                    .sources(InputScanner.extensions(".calc"))
                    .compiler(_ -> UnitResult.none(), null)
                    .keyMaterial((_, _) -> {
                        throw new InternalError("s3cr3t-marker");
                    })
                    .build(), new String[] {"src"});
            return;
        }
        if (args.length == 1 && "shutdown".equals(args[0])) {
            Runtime.getRuntime().addShutdownHook(Thread.ofPlatform().unstarted(() ->
                    DriverMain.exit(FacadeFixtures.driver(), new String[] {"--version"})));
            return;
        }
        throw new IllegalArgumentException("unknown child mode");
    }
}
