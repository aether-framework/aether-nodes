final EmittedClass hello = JvmEmitter.defaults()
        .emit(ClassDesc.of("example.Hello"), classBuilder -> { })
        .emittedOrThrow();
final Path classes = directory.resolve("classes");
try (ClassOutput output = ClassOutput.directory(classes)) {
    output.write(hello);
}
return Files.exists(classes.resolve("example/Hello.class"));
