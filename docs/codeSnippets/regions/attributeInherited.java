final Traversal<Entry> traversal = Traversal.over(Entry::children);
final ParentMap<Entry> parents = traversal.parents(root);
final Attribute<Entry, String> path = Attribute.inherited(
        "path", parents::parent, Entry::name,
        (parentPath, child) -> parentPath + "/" + child.name());
return path.get(guide);
