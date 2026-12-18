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
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.GuestCallSite;
import de.splatgames.aether.nodes.runtime.code.Bounce;
import de.splatgames.aether.nodes.runtime.code.BounceStep;
import de.splatgames.aether.nodes.runtime.code.Codes;
import de.splatgames.aether.nodes.runtime.code.Completion;
import de.splatgames.aether.nodes.runtime.code.StatementCode;
import de.splatgames.aether.nodes.runtime.code.Trampoline;
import de.splatgames.aether.nodes.runtime.frame.Frame;
import de.splatgames.aether.nodes.runtime.frame.SlotKind;
import de.splatgames.aether.nodes.runtime.frame.SlotScope;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;

import java.util.concurrent.atomic.AtomicReference;

/**
 * Supplies complete typed-code and trampoline examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CodeSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private CodeSnippets() {
    }

    /**
     * Runs a metered typed loop over one primitive frame slot.
     *
     * @return the completion, final counter and exact step count
     */
    @NotNull
    public static String codesCountingLoop() {
        // @formatter:off
        // @start region="codesCountingLoop"
        final SlotScope scope = SlotScope.function("counter");
        scope.declare("i", null, SlotKind.PRIMITIVE);
        scope.close();
        final Frame frame = new Frame(scope.layout(), null);
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.UNLIMITED)
                .build();
        final StatementCode loop = Codes.whileLoop(
                Codes.localLessThan(0, 10L),
                Codes.incrementLocal(0, 1L));
        final Completion completion = loop.execute(frame, context);
        return completion + " i=" + frame.getLong(0) + " steps=" + context.stepsUsed();
        // @end
        // @formatter:on
    }

    /**
     * Calls typed object code and observes balanced guest-call depth after its return.
     *
     * @return the value, settled depth and exact step count
     */
    @NotNull
    public static String codesCallAndReturn() {
        // @formatter:off
        // @start region="codesCallAndReturn"
        final SlotScope scope = SlotScope.function("caller");
        scope.close();
        final Frame frame = new Frame(scope.layout(), null);
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.UNLIMITED)
                .build();
        final GuestCallSite callSite = new GuestCallSite("square", Span.of(0, 0, 0));
        final Object result = Codes.call(callSite, (callee, active) -> {
            active.step();
            return 49L;
        }).execute(frame, context);
        return result + " depth=" + context.depth() + " steps=" + context.stepsUsed();
        // @end
        // @formatter:on
    }

    /**
     * Exits a nested loop through an outer numeric label.
     *
     * @return the completion and outer-loop iteration count
     */
    @NotNull
    public static String codesLabelledBreak() {
        // @formatter:off
        // @start region="codesLabelledBreak"
        final SlotScope scope = SlotScope.function("loops");
        scope.declare("outer", null, SlotKind.PRIMITIVE);
        scope.close();
        final Frame frame = new Frame(scope.layout(), null);
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.UNLIMITED)
                .build();
        final StatementCode inner = Codes.whileLoop(
                2, Codes.localLessThan(0, 10L), Codes.breakLoop(1));
        final StatementCode outer = Codes.whileLoop(1, Codes.localLessThan(0, 10L),
                Codes.block(Codes.incrementLocal(0, 1L), inner));
        final Completion completion = outer.execute(frame, context);
        return completion + " outer=" + frame.getLong(0);
        // @end
        // @formatter:on
    }

    /**
     * Sums positive integers through deferred constant-stack bounce steps.
     *
     * @return the literal sum and exact step count
     */
    @NotNull
    public static String trampolineSumDown() {
        // @formatter:off
        // @start region="trampolineSumDown"
        final ExecutionContext context = ExecutionContext.builder()
                .limits(ExecutionLimits.UNLIMITED)
                .build();
        final long[] state = {1_000L, 0L};
        final AtomicReference<BounceStep<Long>> step = new AtomicReference<>();
        step.set(ignored -> {
            state[1] += state[0]--;
            return state[0] == 0L ? Bounce.done(state[1]) : Bounce.more(step.get());
        });
        final Long result = Trampoline.run(Bounce.more(step.get()), context);
        return result + " after " + context.stepsUsed() + " steps";
        // @end
        // @formatter:on
    }
}
