return List.of(
        JvmTypes.parse("int[][]").descriptorString(),
        JvmTypes.parse("java.util.Map$Entry").descriptorString(),
        Objects.requireNonNull(JvmTypes.primitive("void")).descriptorString());
