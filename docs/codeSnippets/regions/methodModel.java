final ClassDesc comparable = ClassDesc.of("java.lang.Comparable");
final TypeVariable t = new TypeVariable("T", comparable);
final MethodModel sort = MethodModel.builder(PrimitiveType.VOID)
        .name("sort")
        .typeParameter(new TypeParameter("T", null,
                List.of(ClassType.parameterized(comparable, TypeArgument.superBound(t)))))
        .parameter(ClassType.parameterized(ConstantDescs.CD_List, TypeArgument.exact(t)), "list")
        .build();
// sort.descriptorString()   -> (Ljava/util/List;)V
// sort.signatureAttribute() -> <T::Ljava/lang/Comparable<-TT;>;>(Ljava/util/List<TT;>;)V
