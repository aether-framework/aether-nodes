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
import de.splatgames.aether.nodes.runtime.GuestCallSite;
import de.splatgames.aether.nodes.runtime.debug.ExecutionHooks;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/**
 * Supplies execution-hook examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DebugSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private DebugSnippets() {
    }

    /**
     * Records statement and call events from one context.
     *
     * @return the literal ordered event log
     */
    @NotNull
    public static String recordHookEvents() {
        // @formatter:off
        // @start region="recordHookEvents"
        final List<String> events = new ArrayList<>();
        final ExecutionHooks hooks = new ExecutionHooks() {
            @Override
            public boolean wantsStatements() {
                return true;
            }

            @Override
            public void onStatement(@NotNull final ExecutionContext context, @NotNull final Span location) {
                events.add("statement " + location.start() + " at depth " + context.depth());
            }

            @Override
            public void onCallEnter(@NotNull final ExecutionContext context, @NotNull final GuestCallSite site) {
                events.add("enter " + site.calleeName());
            }

            @Override
            public void onCallExit(@NotNull final ExecutionContext context, @NotNull final GuestCallSite site) {
                events.add("exit " + site.calleeName());
            }
        };
        final ExecutionContext context = ExecutionContext.builder().hooks(hooks).build();
        context.statement(Span.of(0, 0, 8));
        context.enterCall(new GuestCallSite("square", Span.of(0, 4, 8)));
        try {
            context.statement(Span.of(0, 20, 30));
        } finally {
            context.exitCall();
        }
        return String.join(", ", events);
        // @end
        // @formatter:on
    }

    /**
     * Records call events from one context.
     *
     * <p>Shows the same call hooks as {@link #recordHookEvents()} with wrapped callback signatures.
     *
     * @return the literal ordered call-event log
     */
    @NotNull
    public static String recordCallHooks() {
        // @formatter:off
        // @start region="recordCallHooks"
        final List<String> events = new ArrayList<>();
        final ExecutionHooks hooks = new ExecutionHooks() {
            @Override
            public void onCallEnter(@NotNull final ExecutionContext context,
                                    @NotNull final GuestCallSite site) {
                events.add("enter " + site.calleeName());
            }

            @Override
            public void onCallExit(@NotNull final ExecutionContext context,
                                   @NotNull final GuestCallSite site) {
                events.add("exit " + site.calleeName());
            }
        };
        final ExecutionContext context = ExecutionContext.builder().hooks(hooks).build();
        context.enterCall(new GuestCallSite("square", Span.of(0, 4, 8)));
        context.exitCall();
        return String.join(", ", events);
        // @end
        // @formatter:on
    }
}
