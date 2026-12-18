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

import de.splatgames.aether.nodes.runtime.frame.Declaration;
import de.splatgames.aether.nodes.runtime.frame.Frame;
import de.splatgames.aether.nodes.runtime.frame.SlotKind;
import de.splatgames.aether.nodes.runtime.frame.SlotScope;
import de.splatgames.aether.nodes.runtime.frame.VariableRef;
import org.jetbrains.annotations.NotNull;

/**
 * Supplies complete frame and slot-resolution examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class FrameSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private FrameSnippets() {
    }

    /**
     * Resolves a primitive declaration from a nested function and observes its capture mark.
     *
     * @return the literal declaration, reference and capture summary
     */
    @NotNull
    public static String frameSlotResolution() {
        // @formatter:off
        // @start region="frameSlotResolution"
        final SlotScope outer = SlotScope.function("outer");
        final Declaration declared = outer.declare("value", null, SlotKind.PRIMITIVE);
        final SlotScope nested = outer.nestedFunction("nested");
        final VariableRef captured = nested.resolve("value");
        nested.close();
        outer.close();
        return declared + " " + captured + " captured "
                + outer.layout().isCaptured(SlotKind.PRIMITIVE, 0);
        // @end
        // @formatter:on
    }

    /**
     * Allocates a frame and observes its initialized slots and completion label.
     *
     * @return the literal primitive, object and label summary
     */
    @NotNull
    public static String frameActivation() {
        // @formatter:off
        // @start region="frameActivation"
        final SlotScope scope = SlotScope.function("f");
        scope.declare("number", null, SlotKind.PRIMITIVE);
        scope.declare("value", null, SlotKind.OBJECT);
        scope.close();
        final Frame frame = new Frame(scope.layout(), null);
        frame.setLong(0, 7L);
        return frame.getLong(0) + " " + frame.get(0) + " " + frame.completionLabel();
        // @end
        // @formatter:on
    }
}
