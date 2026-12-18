final ClassType entry = ClassType.parameterized(
        ClassDesc.of("java.util.Map$Entry"),
        TypeArgument.exact(ClassType.of(ConstantDescs.CD_String)),
        TypeArgument.exact(ClassType.of(ConstantDescs.CD_Integer)));
final ClassType e = ClassType.parameterized(
        ClassDesc.of("com.example.E"), TypeArgument.exact(ClassType.of(ConstantDescs.CD_String)));
final ClassType inner = ClassType.member(e, "Inner");
// entry.signatureString() -> Ljava/util/Map$Entry<Ljava/lang/String;Ljava/lang/Integer;>;
// inner.signatureString() -> Lcom/example/E<Ljava/lang/String;>.Inner;
