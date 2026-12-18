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

package de.splatgames.aether.nodes.examples.snippets.testkit;

import de.splatgames.aether.nodes.testkit.fixture.Fixture;
import de.splatgames.aether.nodes.testkit.fixture.FixtureAnnotation;
import de.splatgames.aether.nodes.testkit.fixture.FixtureFile;
import de.splatgames.aether.nodes.testkit.fixture.FixtureSelection;
import org.jetbrains.annotations.NotNull;

/**
 * Contains compiled fixture-markup documentation examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class FixtureSnippets {

    /**
     * Prevents example-container instantiation.
     */
    private FixtureSnippets() {
    }

    /**
     * Parses one diagnostic annotation.
     *
     * @return parsed annotation
     */
    @NotNull
    public static FixtureAnnotation diagnostic() {
        // @formatter:off
        // @start region="fixtureDiagnostic"
        final Fixture fixture = Fixture.parse("""
                port =
                      ^ error[PARSE_MISSING]: expected a value
                """);
        final FixtureAnnotation annotation = fixture.single().annotations().getFirst();
        // @end region="fixtureDiagnostic"
        // @formatter:on
        return annotation;
    }

    /**
     * Selects one file from a multi-file fixture.
     *
     * @return parsed helper file
     */
    @NotNull
    public static FixtureFile multiFile() {
        // @formatter:off
        // @start region="fixtureMultiFile"
        final Fixture fixture = Fixture.parse("""
                //- /main.tiny role:source
                include helper
                //- /helper.tiny
                value = 42
                """);
        final FixtureFile helper = fixture.file("/helper.tiny");
        // @end region="fixtureMultiFile"
        // @formatter:on
        return helper;
    }

    /**
     * Reads a selection delimited by two cursor markers.
     *
     * @return parsed selection
     */
    @NotNull
    public static FixtureSelection cursor() {
        // @formatter:off
        // @start region="fixtureCursor"
        final Fixture fixture = Fixture.parse("call($0value$0)");
        final FixtureSelection selection = fixture.selection();
        // @end region="fixtureCursor"
        // @formatter:on
        return selection;
    }
}
