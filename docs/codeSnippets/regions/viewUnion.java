public sealed interface Item extends AstView permits Section, Entry {

    @NotNull
    ViewType<Item> TYPE = ViewType.union(Section.TYPE, Entry.TYPE);
}

@NotNull
public static @Unmodifiable List<String> viewUnion() {
    final ConfFile file = new ConfFile(configTree().root());
    final List<String> result = file.children(Item.TYPE).stream()
            .map(item -> switch (item) {
                case Section section -> "section " + section.header().name();
                case Entry entry -> "entry " + entry.name();
            })
            .toList();
    // ["section server", "entry debug"]
    return result;
}
