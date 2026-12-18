final TableValue server = TableValue.builder()
        .put("host", StringValue.of("localhost"))
        .put("port", IntegerValue.of(8080))
        .build();
final TableValue reordered = TableValue.builder()
        .put("port", IntegerValue.of(8080))
        .put("host", StringValue.of("localhost"))
        .build();
// server.equals(reordered) -> true
// server.get("port")       -> IntegerValue[value=8080]
