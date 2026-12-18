final CompiledClass box = SignatureCompiler.defaults()
        .classHeader("class Box<T extends Comparable<T>> implements Comparable<Box<T>>")
        .valueOrThrow();
final byte[] bytes = ClassFile.of().build(ClassDesc.of("Box"), builder -> builder
        .withSuperclass(box.superclass())
        .withInterfaceSymbols(box.interfaces())
        .with(SignatureAttribute.of(box.classSignature())));
// ClassFile.of().parse(bytes).interfaces().getFirst().asInternalName() -> java/lang/Comparable
