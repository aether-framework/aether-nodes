final ParentMap<Entry> parents = traversal.parents(root);
final List<String> names = new ArrayList<>();
for (final Entry ancestor : parents.ancestors(guide)) {
    names.add(ancestor.name());
}
return List.copyOf(names);
