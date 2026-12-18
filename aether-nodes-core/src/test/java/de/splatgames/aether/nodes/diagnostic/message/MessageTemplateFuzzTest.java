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

package de.splatgames.aether.nodes.diagnostic.message;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.message.internal.TemplateParser;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * Fuzzes bounded template parsing and exact generated binding.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MessageTemplateFuzzTest {

    @FuzzTest
    @DisplayName("arbitrary templates either reject or bind every parsed placeholder consistently")
    void templatesParseOrReject(@NotNull final FuzzedDataProvider data) {
        final String pattern = data.consumeRemainingAsString();
        final MessageTemplate template;
        try {
            template = MessageTemplate.of(pattern);
        } catch (final IllegalArgumentException ignored) {
            return;
        }
        final List<String> names = template.parameterNames();
        if (new LinkedHashSet<>(names).size() != names.size()) {
            throw new AssertionError("template exposed duplicate parameter names");
        }
        final List<Arg> arguments = new ArrayList<>(names.size());
        for (final String name : names) {
            arguments.add(Arg.text(name, "<" + name + ">"));
        }
        final String rendered = template.bind(arguments).toPlainString();
        final TemplateParser.Parsed parsed = TemplateParser.parse(pattern);
        for (final String literal : parsed.literals()) {
            if (!rendered.contains(literal)) {
                throw new AssertionError("rendered message lost a literal segment");
            }
        }
        for (final String name : names) {
            if (!rendered.contains("<" + name + ">")) {
                throw new AssertionError("rendered message lost a bound argument");
            }
        }
    }
}
