final ConfFile first = new ConfFile(configTree().root());
final Entry entry = first.child(Entry.TYPE);
final ViewPtr<Entry> pointer = ViewPtr.of(entry, Entry.TYPE);
final ConfFile second = new ConfFile(configTree().root());
final String result = pointer.resolve(second.syntax().tree()).name();
// "debug"
return result;
