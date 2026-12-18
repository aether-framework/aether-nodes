@NotNull
public static CompilerDriver driver() {
    return CompilerDriver.simple("calc", "1.0.0")
            .sourceExtension(".calc")
            .anchor(CalcCli.class)
            .compileEach(CalcCli::compile)
            .build();
}
