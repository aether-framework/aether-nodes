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

package de.splatgames.aether.nodes.ir.pass;

import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Objects;
import java.util.concurrent.Executor;

/**
 * Runs a fixed submitted batch synchronously in reverse order after the final submission.
 *
 * <p>The deterministic reversal exercises the concurrent fan-out path without timing assumptions or sleeping.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ShuffledExecutor implements Executor {

    /**
     * Number of commands in the one expected batch.
     */
    private final int expected;

    /**
     * Commands retained until the batch is complete.
     */
    @NotNull
    private final ArrayList<Runnable> commands = new ArrayList<>();

    /**
     * Creates a reverse-order executor for one fixed batch.
     *
     * @param expected positive expected command count
     */
    ShuffledExecutor(final int expected) {
        if (expected <= 0) {
            throw new IllegalArgumentException("expected must be positive");
        }
        this.expected = expected;
    }

    /**
     * Retains a command and runs the complete batch in reverse at the expected size.
     *
     * @param command non-null command
     * @throws NullPointerException if {@code command} is {@code null}
     * @throws IllegalStateException if more than the configured batch is submitted
     */
    @Override
    public synchronized void execute(@NotNull final Runnable command) {
        this.commands.add(Objects.requireNonNull(command, "command"));
        if (this.commands.size() > this.expected) {
            throw new IllegalStateException("too many commands");
        }
        if (this.commands.size() == this.expected) {
            for (int index = this.commands.size() - 1; index >= 0; index--) {
                this.commands.get(index).run();
            }
        }
    }
}
