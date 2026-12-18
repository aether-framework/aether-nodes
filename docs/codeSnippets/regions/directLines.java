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
