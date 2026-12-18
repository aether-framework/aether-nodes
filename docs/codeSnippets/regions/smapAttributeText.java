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
