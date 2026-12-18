@NotNull
public static PacketReader trampoline(@NotNull final List<Leaf> leaves) {
    final List<Leaf> plan = copyLeaves(leaves);
    MethodHandle tree = MethodHandles.identity(long[].class).asCollector(long[].class, plan.size());
    for (int index = plan.size() - 1; index >= 0; index--) {
        final Leaf leaf = plan.get(index);
        final MethodHandle add = MethodHandles.insertArguments(SUM, 1, leaf.offset());
        final MethodHandle reader = MethodHandles.filterArguments(reader(leaf.type()), 1, add);
        tree = MethodHandles.collectArguments(tree, index, reader);
    }
    final int[] reorder = new int[plan.size() * 2];
    for (int index = 0; index < plan.size(); index++) {
        reorder[index * 2] = 0;
        reorder[index * 2 + 1] = 1;
    }
    final MethodHandle rawTarget = MethodHandles.permuteArguments(
            tree,
            MethodType.methodType(long[].class, ByteBuffer.class, int.class),
            reorder);
    final MethodHandle target = MethodHandles.filterArguments(rawTarget, 0, REQUIRE_BUFFER, REQUIRE_OFFSET);
    return Trampolines.implement(DefinerAnchor.framework(), PacketReader.class, target);
}
