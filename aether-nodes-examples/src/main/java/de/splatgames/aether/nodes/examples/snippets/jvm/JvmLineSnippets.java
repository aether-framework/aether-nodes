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

package de.splatgames.aether.nodes.examples.snippets.jvm;

import de.splatgames.aether.nodes.emit.sourcemap.SmapOptions;
import de.splatgames.aether.nodes.jvm.EmittedClass;
import de.splatgames.aether.nodes.jvm.JvmEmitter;
import de.splatgames.aether.nodes.jvm.line.JvmSmap;
import de.splatgames.aether.nodes.jvm.line.LineMapper;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.util.Objects;

/**
 * Supplies complete JVM line-mapping and source-debug-extension examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class JvmLineSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private JvmLineSnippets() {
    }

    /**
     * Emits one synthetic line identifier and recovers its exact source span.
     *
     * @return whether generated line 1 maps back to the marked span
     */
    public static boolean syntheticLines() {
        // @formatter:off
        // @start region="syntheticLines"
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest.g", "value"));
        final LineMapper lines = LineMapper.synthetic();
        final EmittedClass emitted = JvmEmitter.defaults().emit(
                ClassDesc.of("example.SyntheticLines"), lines, classBuilder -> classBuilder.withMethodBody(
                        "run", MethodTypeDesc.of(ConstantDescs.CD_void),
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            lines.mark(code, unit.span(0, 5));
                            code.return_();
                        })).emittedOrThrow();
        return unit.span(0, 5).equals(emitted.lineMap().spanOf(1));
        // @end
        // @formatter:on
    }

    /**
     * Emits the physical second line of a two-line source unit.
     *
     * @return the derived source-file name and mapped physical-line span
     */
    @NotNull
    public static String directLines() {
        // @formatter:off
        // @start region="directLines"
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("src/guest.g", "first\nsecond\n"));
        final LineMapper lines = LineMapper.direct(sources, unit.id());
        final EmittedClass emitted = JvmEmitter.defaults().emit(
                ClassDesc.of("example.DirectLines"), lines, classBuilder -> classBuilder.withMethodBody(
                        "run", MethodTypeDesc.of(ConstantDescs.CD_void),
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            lines.mark(code, unit.span(8, 10));
                            code.return_();
                        })).emittedOrThrow();
        final Span mapped = Objects.requireNonNull(emitted.lineMap().spanOf(2));
        return emitted.lineMap().sourceFileName() + " " + mapped.start() + ".." + mapped.end();
        // @end
        // @formatter:on
    }

    /**
     * Exports the direct line table of one emitted class as SMAP text.
     *
     * @return complete LF-terminated SMAP
     */
    @NotNull
    public static String smapAttributeText() {
        // @formatter:off
        // @start region="smapAttributeText"
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("src/direct.g", "first\nsecond\n"));
        final LineMapper lines = LineMapper.direct(sources, unit.id());
        final EmittedClass emitted = JvmEmitter.defaults().emit(
                ClassDesc.of("example.DirectSmap"), lines,
                classBuilder -> classBuilder.withMethodBody(
                        "run", MethodTypeDesc.of(ConstantDescs.CD_void),
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            lines.mark(code, unit.span(6, 12));
                            code.return_();
                        })).emittedOrThrow();
        return JvmSmap.smap(emitted, sources, SmapOptions.defaults());
        // @end
        // @formatter:on
    }

    /**
     * Embeds a generated SMAP as the class's sole source-debug extension.
     *
     * @return whether the rewritten class contains the extension
     */
    public static boolean embedSmap() {
        // @formatter:off
        // @start region="embedSmap"
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("guest.g", "value"));
        final LineMapper lines = LineMapper.synthetic();
        final EmittedClass emitted = JvmEmitter.defaults().emit(
                ClassDesc.of("example.Generated"), lines, classBuilder -> classBuilder.withMethodBody(
                        "run", MethodTypeDesc.of(ConstantDescs.CD_void),
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                            lines.mark(code, unit.span());
                            code.return_();
                        })).emittedOrThrow();
        final EmittedClass debug = JvmSmap.embed(emitted, sources, SmapOptions.defaults());
        return ClassFile.of().parse(debug.bytes()).findAttribute(Attributes.sourceDebugExtension()).isPresent();
        // @end
        // @formatter:on
    }
}
