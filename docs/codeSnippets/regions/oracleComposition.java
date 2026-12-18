final ClassInfo inner = ClassInfo.present("com/example/Outer$Inner", ClassKind.CLASS)
        .nestKind(NestKind.INNER_MEMBER)
        .outerInternalName("com/example/Outer")
        .build();
final ClassOracle oracle = ClassOracle.caching(
        ClassOracle.of(List.of(inner)).orElse(ClassOracle.platform()), 4_096);
// oracle.lookup("com/example/Outer$Inner").nestKind() -> NestKind.INNER_MEMBER
// oracle.lookup("java/util/Map$Entry").kind()         -> ClassKind.INTERFACE
// oracle.lookup("com/example/Missing").status()       -> LookupStatus.ABSENT
