final ResourceId app = ResourceId.parse("file:///project/conf/app.cfg");
final List<String> identities = List.of(
        Objects.requireNonNull(app.resolve("../shared/net.cfg")).canonical(),
        Objects.requireNonNull(app.parent()).canonical(),
        app.displayName());
// ["file:///project/shared/net.cfg", "file:///project/conf/", "app.cfg"]
return identities;
