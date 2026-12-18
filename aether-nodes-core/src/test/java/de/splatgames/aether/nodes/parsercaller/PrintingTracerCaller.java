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

package de.splatgames.aether.nodes.parsercaller;

import de.splatgames.aether.nodes.parse.ParseTracer;
import org.jetbrains.annotations.NotNull;

/**
 * Invokes a parser tracer from a package outside the parser implementation package.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class PrintingTracerCaller {

    /**
     * Prevents instantiation of this test fixture.
     */
    private PrintingTracerCaller() {
    }

    /**
     * Opens an event-mode marker through the external caller frame.
     *
     * @param tracer the tracer to invoke
     */
    public static void open(@NotNull final ParseTracer tracer) {
        tracer.open(0);
    }
}
