final ConfigPath path = ConfigPath.of(section, key);
final String text = line.text(value);
if (text.isEmpty()) {
    config.clear(layer, path, line.span(entry.key()));
} else {
    config.define(Definition.builder(path, ConfCheck.literal(text))
            .layer(layer)
            .site(line.span(entry.key()))
            .keySite(line.span(entry.key()))
            .valueSite(line.span(value))
            .build());
}
