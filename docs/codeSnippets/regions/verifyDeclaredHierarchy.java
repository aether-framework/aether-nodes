final ClassDesc service = ClassDesc.of("example.Service");
final ClassDesc implementation = ClassDesc.of("example.ServiceImpl");
final JvmEmitter emitter = JvmEmitter.builder()
        .declareClass(service, ConstantDescs.CD_Object)
        .declareClass(implementation, service)
        .verify(VerifyPolicy.ALWAYS)
        .build();
return emitter.emit(implementation, classBuilder -> classBuilder.withSuperclass(service));
