final ClassDesc base = ClassDesc.of("gen.Base");
final ClassDesc child = ClassDesc.of("gen.Child");
final JvmEmitter emitter = JvmEmitter.builder()
        .declareClass(base, ConstantDescs.CD_Object)
        .declareClass(child, base)
        .verify(VerifyPolicy.ALWAYS)
        .build();
final JvmEmitResult result = emitter.emit(child, classBuilder ->
        classBuilder.withSuperclass(base).withMethodBody(
                "choose", MethodTypeDesc.of(base, ConstantDescs.CD_boolean),
                ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                    final Label useBase = code.newLabel();
                    final Label done = code.newLabel();
                    code.iload(0).ifeq(useBase).aconst_null().checkcast(child).goto_(done);
                    code.labelBinding(useBase).aconst_null().checkcast(base).labelBinding(done).areturn();
                }));
return result.isEmitted();
