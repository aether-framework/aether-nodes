final CompilerDriver driver = CompilerDriver.simple("calc", "1.0.0")
        .sourceExtension(".calc")
        .compileEach(DriverSnippets::compile)
        .anchor(DriverSnippets.class)
        .build();
