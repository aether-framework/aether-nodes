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

package de.splatgames.aether.nodes.maven.plugin;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.constantpool.PoolEntry;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that the worker task's plugin-package class closure remains Maven-independent.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ForkedTaskClosureTest {

    /**
     * Prefix shared by every production type intentionally loaded into the worker closure.
     */
    private static final String PLUGIN_PREFIX = "de/splatgames/aether/nodes/maven/plugin/";

    @Test
    @DisplayName("the worker task reaches only the literal Maven-independent plugin class closure")
    void pinsMavenIndependentClosure() throws Exception {
        final Set<String> visited = new LinkedHashSet<>();
        final Set<String> mavenReferences = new LinkedHashSet<>();
        final Deque<String> pending = new ArrayDeque<>();
        pending.add(PLUGIN_PREFIX + "ForkedDriverTask");

        while (!pending.isEmpty()) {
            final String internalName = pending.removeFirst();
            if (!visited.add(internalName)) {
                continue;
            }
            final ClassModel model = classModel(internalName);
            for (final PoolEntry entry : model.constantPool()) {
                if (entry instanceof ClassEntry classEntry) {
                    final String referenced = classEntry.asInternalName();
                    if (referenced.startsWith("org/apache/maven/")) {
                        mavenReferences.add(internalName + " -> " + referenced);
                    }
                    if (referenced.startsWith(PLUGIN_PREFIX) && !visited.contains(referenced)) {
                        pending.addLast(referenced);
                    }
                }
            }
        }

        assertAll(
                () -> assertThat(mavenReferences).isEmpty(),
                () -> assertThat(visited).containsExactlyInAnyOrder(
                        PLUGIN_PREFIX + "ForkedDriverTask",
                        PLUGIN_PREFIX + "ForkedDriverRequest",
                        PLUGIN_PREFIX + "ForkedDriverResponse",
                        PLUGIN_PREFIX + "ForkWire",
                        PLUGIN_PREFIX + "ForkWire$RequestCodec",
                        PLUGIN_PREFIX + "ForkWire$ResponseCodec",
                        PLUGIN_PREFIX + "BoundedText",
                        PLUGIN_PREFIX + "CompileOutcome",
                        PLUGIN_PREFIX + "ProviderDiscovery",
                        PLUGIN_PREFIX + "ProviderSelection",
                        PLUGIN_PREFIX + "ProviderSelection$Selected",
                        PLUGIN_PREFIX + "ProviderSelection$Problem"));
    }

    /**
     * Parses one class in the task's own package without loading it.
     *
     * @param internalName slash-separated binary name
     * @return parsed class-file model
     * @throws IOException if the class resource cannot be read
     */
    @NotNull
    private static ClassModel classModel(@NotNull final String internalName) throws IOException {
        final String resource = "/" + internalName + ".class";
        try (InputStream input = Objects.requireNonNull(
                ForkedDriverTask.class.getResourceAsStream(resource),
                resource)) {
            return ClassFile.of().parse(input.readAllBytes());
        }
    }
}
