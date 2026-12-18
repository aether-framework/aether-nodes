final TypeVariable t = new TypeVariable("T", ConstantDescs.CD_Object);
final ClassHeaderModel box = ClassHeaderModel.builder(ClassHeaderModel.Kind.CLASS)
        .name("Box")
        .typeParameter(TypeParameter.unbounded("T"))
        .superinterface(ClassType.parameterized(
                ClassDesc.of("java.lang.Comparable"), TypeArgument.exact(t)))
        .build();
// box.signatureAttribute()
// -> <T:Ljava/lang/Object;>Ljava/lang/Object;Ljava/lang/Comparable<TT;>;
