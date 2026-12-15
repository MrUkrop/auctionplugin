package ru.example.auction;

public enum SortMode {
    CHEAPEST_FIRST("• Сначала дешевые", "✔ Сначала дешевые"),
    MOST_EXPENSIVE_FIRST("• Сначала дорогие", "✔ Сначала дорогие"),
    CHEAPEST_PER_UNIT("• Сначала дешевые за ед. товара", "✔ Сначала дешевые за ед. товара"),
    MOST_EXPENSIVE_PER_UNIT("• Сначала дорогие за ед. товара", "✔ Сначала дорогие за ед. товара"),
    NEWEST_FIRST("• Сначала новые", "✔ Сначала новые"),
    OLDEST_FIRST("• Сначала старые", "✔ Сначала старые");

    public final String bulletLine;
    public final String checkLine;

    SortMode(String bulletLine, String checkLine) {
        this.bulletLine = bulletLine;
        this.checkLine = checkLine;
    }

    public SortMode next() {
        SortMode[] v = values();
        return v[(ordinal() + 1) % v.length];
    }
}
