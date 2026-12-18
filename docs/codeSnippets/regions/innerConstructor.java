final MethodModel constructor = MethodModel.builder(PrimitiveType.VOID)
        .constructor(ConstructorShape.INNER, ClassDesc.of("com.example.E"))
        .parameter(PrimitiveType.INT, "a")
        .build();
// constructor.descriptorString()   -> (Lcom/example/E;I)V
// constructor.signatureAttribute() -> null
