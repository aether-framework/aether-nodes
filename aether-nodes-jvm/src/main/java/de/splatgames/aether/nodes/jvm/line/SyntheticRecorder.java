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

package de.splatgames.aether.nodes.jvm.line;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.jvm.JvmCodes;
import de.splatgames.aether.nodes.jvm.JvmEmitFailure;
import de.splatgames.aether.nodes.jvm.internal.ClassFileFailures;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;

import java.lang.classfile.CodeBuilder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Allocates stable unsigned 16-bit identifiers in first-mark order for one emitted class.
 *
 * <p>The lookup map is never iterated into output. The ordered snapshot is rebuilt from the allocation-order list, so
 * hash iteration order cannot affect emitted metadata.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SyntheticRecorder extends LineRecorder {

    /**
     * Maximum source-file text retained by the mapper's bounded spelling.
     */
    private static final int MAX_TO_STRING_SOURCE = 160;

    /**
     * Exact configured source-file value used in the mapper spelling.
     */
    @NotNull
    private final String sourceFileName;

    /**
     * Identity allocation lookup by structural span value.
     */
    @NotNull
    private final Map<Span, Integer> lines = new HashMap<>();

    /**
     * Spans in identifier order, where index zero represents JVM line one.
     */
    @NotNull
    private final ArrayList<Span> spans = new ArrayList<>();

    /**
     * Creates an empty synthetic allocation table.
     *
     * @param sourceFileName the validated exact class-file source name
     */
    SyntheticRecorder(@NotNull final String sourceFileName) {
        super(sourceFileName);
        this.sourceFileName = sourceFileName;
    }

    /**
     * Reuses a span's identifier or allocates the next representable identifier.
     *
     * @param code the already ownership-checked builder, unused because ids span all methods
     * @param span the marked source span
     * @return the existing or newly allocated JVM line
     * @throws de.splatgames.aether.nodes.jvm.internal.LineAbort if the span would need identifier 65,536
     */
    @Override
    int lineOf(@NotNull final CodeBuilder code, @NotNull final Span span) {
        final Integer existing = this.lines.get(span);
        if (existing != null) {
            return existing;
        }
        if (this.spans.size() == 65_535) {
            final Diagnostic diagnostic = Diagnostic.builder(
                            JvmCodes.LINE_TABLE_OVERFLOW,
                            JvmCodes.LINE_TABLE_OVERFLOW.template().bind(
                                    Arg.code("class", ClassFileFailures.binaryName(this.owner()))))
                    .primary(span, "the 65536th distinct source position")
                    .help("split the generated code into several classes")
                    .build();
            return this.abort(JvmEmitFailure.LINE_TABLE_OVERFLOW, diagnostic);
        }
        final int line = this.spans.size() + 1;
        this.lines.put(span, line);
        this.spans.add(span);
        return line;
    }

    /**
     * Copies allocation-order entries directly into ascending integer-key order.
     *
     * @return a fresh ordered map of every allocated identifier
     */
    @NotNull
    @Override
    SortedMap<Integer, Span> copyEntries() {
        final SortedMap<Integer, Span> result = new TreeMap<>();
        for (int index = 0; index < this.spans.size(); index++) {
            result.put(index + 1, this.spans.get(index));
        }
        return result;
    }

    /**
     * Returns the parameterless factory spelling used in lifecycle errors.
     *
     * @return {@code LineMapper.synthetic()}
     */
    @NotNull
    @Override
    String factoryDisplay() {
        return "LineMapper.synthetic()";
    }

    /**
     * Returns the bounded configured factory spelling.
     *
     * @return a source-like synthetic factory invocation
     */
    @NotNull
    @Override
    String mapperDisplay() {
        return "LineMapper.synthetic(\""
                + ClassFileFailures.summarize(this.sourceFileName, MAX_TO_STRING_SOURCE) + "\")";
    }
}
