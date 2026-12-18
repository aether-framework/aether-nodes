final EmittedClass hello = JvmEmitter.defaults()
        .emit(ClassDesc.of("example.Hello"), classBuilder -> { })
        .emittedOrThrow();
final Path jar = directory.resolve("hello.jar");
try (ClassOutput output = ClassOutput.jar(jar, JarSpec.reproducible()
        .withManifestAttribute("Main-Class", "example.Hello"))) {
    output.write(hello);
}
try (JarFile archive = new JarFile(jar.toFile())) {
    return archive.stream().map(ZipEntry::getName).toList();
}
