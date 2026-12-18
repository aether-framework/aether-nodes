@NotNull
public static PacketReader interpreter(@NotNull final List<Leaf> leaves) {
    final List<Leaf> plan = copyLeaves(leaves);
    return (buffer, offset) -> {
        Objects.requireNonNull(buffer, "buffer");
        requireOffset(offset);
        final long[] values = new long[plan.size()];
        for (int index = 0; index < plan.size(); index++) {
            final Leaf leaf = plan.get(index);
            values[index] = read(leaf.type(), buffer, offset + leaf.offset());
        }
        return values;
    };
}
