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
