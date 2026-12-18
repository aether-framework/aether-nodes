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

package de.splatgames.aether.nodes.examples.snippets.runtime;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ThunkCycleDetected;
import de.splatgames.aether.nodes.runtime.lazy.Thunk;
import org.jetbrains.annotations.NotNull;

import java.util.concurrent.atomic.AtomicReference;

/**
 * Supplies lazy-value and cycle examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LazySnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private LazySnippets() {
    }

    /**
     * Forces one computation twice while memoizing its result.
     *
     * @return the literal values and computation-call count
     */
    @NotNull
    public static String forceLazyValue() {
        // @formatter:off
        // @start region="forceLazyValue"
        final int[] calls = new int[1];
        final Thunk<Long> value = Thunk.of("answer", null, context -> {
            calls[0]++;
            context.step();
            return 42L;
        });
        final ExecutionContext context = ExecutionContext.builder().build();
        return value.force(context) + " " + value.force(context) + " " + calls[0];
        // @end
        // @formatter:on
    }

    /**
     * Detects blackholed self-dependency as a cycle abort.
     *
     * @return the literal diagnostic message and cycle-chain length
     */
    @NotNull
    public static String detectThunkCycle() {
        // @formatter:off
        // @start region="detectThunkCycle"
        final AtomicReference<Thunk<Long>> self = new AtomicReference<>();
        final Thunk<Long> loop = Thunk.of("loop", null, context -> self.get().force(context));
        self.set(loop);
        try {
            loop.force(ExecutionContext.builder().build());
            return "unexpected";
        } catch (final ThunkCycleDetected cycle) {
            return cycle.getMessage() + " " + cycle.chain().size();
        }
        // @end
        // @formatter:on
    }
}
