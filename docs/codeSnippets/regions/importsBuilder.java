final Imports imports = Imports.builder()
        .single("java.time.Instant")
        .onDemand("java.util")
        .currentPackage("com.example.model")
        .build();
// imports.singleTypeImports() -> [java.time.Instant]
