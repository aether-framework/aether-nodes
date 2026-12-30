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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Ends a command-line JVM after running a library-first {@link CompilerDriver}.
 *
 * <p>No other framework entry point deliberately ends the JVM. A shutdown hook requests cooperative cancellation and
 * gives the build up to two seconds to finish. On POSIX systems, SIGINT therefore retains the operating-system status
 * {@code 130}; SIGTERM normally retains {@code 143}. Once shutdown has begun, hook registration or removal can fail
 * and this entry point returns instead of invoking {@link System#exit(int)}, because a second exit request can block
 * indefinitely. Heap exhaustion maps to {@link ExitCode#ENVIRONMENT}; any other throwable escaping the driver maps to
 * {@link ExitCode#INTERNAL_ERROR} after a best-effort line on standard error that names its class but not its message.
 *
 * <h2>Application entry point</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=driverMainEntry :
 * public static final class Main {
 *     private Main() {
 *     }
 *
 *     public static void main(final String[] args) {
 *         DriverMain.exit(createCalcDriver(), args);
 *     }
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <p>The type is stateless and thread-safe. An application normally invokes it once from its {@code main} method.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CompilerDriver#run(String[])
 */
public final class DriverMain {

    /**
     * Prevents construction of the process entry-point holder.
     */
    private DriverMain() {
    }

    /**
     * Runs a driver, flushes process streams and exits with the folded result code.
     *
     * <p>The method returns normally without exiting when JVM shutdown is already in progress and the hook cannot be
 * registered or removed.
     *
     * @param driver configured compiler driver
     * @param args raw command-line arguments
     * @throws NullPointerException if {@code driver}, {@code args}, or an argument element is {@code null}
     */
    public static void exit(@NotNull final CompilerDriver driver,
            @NotNull final String @NotNull [] args) {
        final int status = run(driver, args);
        if (status != -1) {
            System.exit(status);
        }
    }

    /**
     * Runs the entry-point lifecycle without issuing the final process exit.
     *
     * @param driver configured compiler driver
     * @param args raw command-line arguments
     * @return process status, or {@code -1} when shutdown is already in progress
     * @throws NullPointerException if {@code driver}, {@code args}, or an argument element is {@code null}
     */
    static int run(@NotNull final CompilerDriver driver,
            @NotNull final String @NotNull [] args) {
        Objects.requireNonNull(driver, "driver");
        final String[] copied = Objects.requireNonNull(args, "args").clone();
        for (int index = 0; index < copied.length; index++) {
            Objects.requireNonNull(copied[index], "args[" + index + "]");
        }
        try (CancellationSource source = CancellationSource.create()) {
            final CountDownLatch finished = new CountDownLatch(1);
            final Thread hook = Thread.ofPlatform()
                    .name("aether-driver-shutdown")
                    .unstarted(() -> {
                        source.cancel();
                        boolean interrupted = false;
                        try {
                            finished.await(2L, TimeUnit.SECONDS);
                        } catch (final InterruptedException _) {
                            interrupted = true;
                        }
                        if (interrupted) {
                            Thread.currentThread().interrupt();
                        }
                    });
            final boolean registered = register(hook);
            final int status;
            try {
                status = invoke(driver, copied, source.token());
            } finally {
                finished.countDown();
                System.out.flush();
                System.err.flush();
            }
            if (!registered) {
                return -1;
            }
            try {
                Runtime.getRuntime().removeShutdownHook(hook);
            } catch (final IllegalStateException _) {
                return -1;
            }
            return status;
        }
    }

    /**
     * Converts the only failures allowed to escape the library facade into process statuses.
     *
     * @param driver configured driver
     * @param args validated argument copy
     * @param cancellation shutdown-linked token
     * @return process status
     */
    private static int invoke(@NotNull final CompilerDriver driver,
            @NotNull final String @NotNull [] args,
            @NotNull final Cancellation cancellation) {
        try {
            return driver.run(args, cancellation).exitCode().code();
        } catch (final OutOfMemoryError _) {
            return ExitCode.ENVIRONMENT.code();
        } catch (final Throwable failure) {
            try {
                System.err.print("internal error: " + failure.getClass().getName() + '\n');
            } catch (final Throwable _) {
                // No safer fallback exists at the process boundary.
            }
            return ExitCode.INTERNAL_ERROR.code();
        }
    }

    /**
     * Registers the cancellation hook unless JVM shutdown has already begun.
     *
     * @param hook unstarted platform hook
     * @return whether registration succeeded
     */
    private static boolean register(@NotNull final Thread hook) {
        try {
            Runtime.getRuntime().addShutdownHook(hook);
            return true;
        } catch (final IllegalStateException _) {
            return false;
        }
    }
}
