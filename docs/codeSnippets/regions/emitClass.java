final JvmEmitResult result = JvmEmitter.defaults().emit(
        ClassDesc.of("com.example.Answer"), LineMapper.none(), classBuilder ->
                classBuilder.withMethodBody(
                        "answer", MethodTypeDesc.of(ConstantDescs.CD_int),
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_STATIC,
                        code -> code.bipush(42).ireturn()));
return switch (result) {
    case JvmEmitResult.Emitted success -> success.emitted().classFilePath() + " "
            + success.emitted().methods().getFirst().codeLength();
    case JvmEmitResult.Failed failure -> failure.diagnostic().message().toPlainString();
};
