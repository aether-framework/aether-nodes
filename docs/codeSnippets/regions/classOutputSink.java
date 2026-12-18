final EmittedClass hello = JvmEmitter.defaults()
        .emit(ClassDesc.of("example.Hello"), classBuilder -> { })
        .emittedOrThrow();
final Map<String, byte[]> classes = new TreeMap<>();
try (ClassOutput output = ClassOutput.of(classes::put)) {
    output.write(hello);
}
return List.copyOf(classes.keySet());
