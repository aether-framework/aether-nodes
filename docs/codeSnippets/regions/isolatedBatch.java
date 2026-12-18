final ClassDesc mainName = ClassDesc.of("example.gen.Main");
final ClassDesc helperName = ClassDesc.of("example.gen.Helper");
final EmittedClass helper = JvmEmitter.defaults().emit(
        helperName, classBuilder -> classBuilder
                .withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL)
                .withMethodBody(
                        "value", MethodTypeDesc.of(ConstantDescs.CD_int),
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                        code -> code.bipush(7).ireturn())).emittedOrThrow();
final EmittedClass main = JvmEmitter.defaults().emit(
        mainName, classBuilder -> classBuilder
                .withFlags(ClassFile.ACC_PUBLIC | ClassFile.ACC_FINAL)
                .withMethodBody(
                        "run", MethodTypeDesc.of(ConstantDescs.CD_int),
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                        code -> code.invokestatic(
                                helperName, "value", MethodTypeDesc.of(ConstantDescs.CD_int)).ireturn()))
        .emittedOrThrow();
final DefinedBatch batch = ClassDefiner.isolatedLoader(JvmDefineSnippets.class.getClassLoader())
        .defineAll(List.of(main, helper));
return (int) batch.get(mainName)
        .findStatic("run", MethodTypeDesc.of(ConstantDescs.CD_int)).invokeExact();
