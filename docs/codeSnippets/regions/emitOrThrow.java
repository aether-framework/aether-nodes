try {
    final JvmEmitResult result = JvmEmitter.defaults().emit(
            ClassDesc.of("p.TooLarge"), classBuilder -> classBuilder.withMethodBody(
                    "big", MethodTypeDesc.of(ConstantDescs.CD_void),
                    ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC, code -> {
                        for (int index = 0; index < 70_000; index++) {
                            code.nop();
                        }
                        code.return_();
                    }));
    result.emittedOrThrow();
    return "emitted";
} catch (final JvmEmitException exception) {
    return exception.failure().failure() + " " + exception.failure().diagnostic().code().id();
}
