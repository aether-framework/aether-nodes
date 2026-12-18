enum Label {
    PARENT,
    NAMED_IMPORT,
    STAR_IMPORT
}
final LabelOrder<Label> order = LabelOrder.builder(Label.class)
        .tier(Label.NAMED_IMPORT)
        .declarationsWith()
        .tier(Label.STAR_IMPORT)
        .build();
return order.tierCount() + " " + order.declarationsTier() + " " + order.tierOf(Label.PARENT);
