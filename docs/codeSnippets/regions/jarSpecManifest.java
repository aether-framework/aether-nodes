final JarSpec spec = JarSpec.reproducible()
        .withManifestAttribute("Main-Class", "example.Hello")
        .withResource("banner.txt", new byte[]{'H', 'i'});
final Path jar = directory.resolve("application.jar");
try (ClassOutput output = ClassOutput.jar(jar, spec)) {
    output.write(JvmEmitter.defaults()
            .emit(ClassDesc.of("example.Hello"), classBuilder -> { })
            .emittedOrThrow());
}
try (JarFile archive = new JarFile(jar.toFile())) {
    return archive.getManifest().getMainAttributes().getValue("Main-Class");
}
