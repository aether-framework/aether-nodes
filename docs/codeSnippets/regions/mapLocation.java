final PresumedNames.Builder names = PresumedNames.builder();
final String key = names.register(unit);
final LocationMapper mapper = LocationMapper.of(names.build(), sources, null, null, null);
return mapper.map(ToolLocation.of(key, line, 0, ToolLocation.ColumnKind.UNKNOWN));
