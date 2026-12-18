final SourceMap sources = SourceMap.create();
final ResourceId app = ResourceId.parse("file:///project/app.cfg");
final SourceUnit first = sources.addRoot(
        SourceText.of("app.cfg", "@include \"net.cfg\"\n"), app);
final SourceUnit again = sources.addRoot(
        SourceText.of("app.cfg", "@include \"net.cfg\"\n"), app);
final SourceUnit net = sources.addIncluded(
        first.span(0, 18),
        SourceText.of("net.cfg", "port = 80\n"),
        Objects.requireNonNull(app.resolve("net.cfg")));
final List<IncludeFrame> frames = sources.includeStack(net.id());
// "#0 #0 #1 included net.cfg (10 chars) 1"
return first.id() + " " + again.id() + " " + net + " " + frames.size();
