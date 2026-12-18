final ClassInfo entry = ClassInfo.present("java/util/Map$Entry", ClassKind.INTERFACE)
        .nestKind(NestKind.STATIC_MEMBER)
        .outerInternalName("java/util/Map")
        .typeParameterCount(2)
        .build();
// entry.status()             -> LookupStatus.PRESENT
// entry.outerInternalName()  -> java/util/Map
// entry.typeParameterCount() -> 2
