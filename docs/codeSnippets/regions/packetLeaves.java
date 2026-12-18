@NotNull
static List<Leaf> leaves(@NotNull final Resolved resolved, @NotNull final Layout root) {
    Objects.requireNonNull(resolved, "resolved");
    Objects.requireNonNull(root, "root");
    final Integer rootSize = resolved.sizes().get(root);
    if (rootSize == null || rootSize < 0) {
        throw new IllegalArgumentException("layout " + root.name().text() + " has no fixed size");
    }
    final List<Leaf> result = new ArrayList<>();
    final ArrayDeque<Frame> stack = new ArrayDeque<>();
    stack.push(new Frame(root, 0, 0));
    while (!stack.isEmpty()) {
        final Frame frame = stack.pop();
        if (frame.index() >= frame.layout().fields().size()) {
            continue;
        }
        final Field field = frame.layout().fields().get(frame.index());
        final FieldType type = resolved.fields().get(frame.layout()).get(frame.index());
        final int size = fieldSize(resolved, root, type);
        stack.push(new Frame(frame.layout(), frame.index() + 1, frame.offset() + size));
        switch (type) {
            case Builtin builtin -> {
                if (result.size() == MAX_LEAVES) {
                    throw new IllegalArgumentException(
                            root.name().text() + " has more than " + MAX_LEAVES + " primitive fields");
                }
                result.add(new Leaf(frame.offset(), builtin.name(), field.nameSpan()));
            }
            case Nested nested -> {
                if (size != 0) {
                    stack.push(new Frame(nested.target(), 0, frame.offset()));
                }
            }
            case Poison _ -> throw new IllegalArgumentException(
                    "layout " + root.name().text() + " contains an unresolved field");
        }
    }
    return List.copyOf(result);
}
