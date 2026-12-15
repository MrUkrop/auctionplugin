package ru.example.auction;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

public class AuctionGui {

    public static final int PER_PAGE = 45;

    public static String color(String s) {
        return ChatColor.translateAlternateColorCodes('&', s);
    }

    public static ItemStack makeItem(Material mat, String name, List<String> lore) {
        ItemStack stack = new ItemStack(mat);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(name);
            if (lore != null && !lore.isEmpty()) meta.setLore(lore);
            stack.setItemMeta(meta);
        }
        return stack;
    }

    public static ItemStack boughtBarrier() {
        return makeItem(Material.BARRIER, color("&cЭтот предмет уже купили"), Collections.emptyList());
    }

    public static void open(Player p, AuctionManager mgr, SortMode sort, int page, Filter filter) {
        List<AuctionManager.Lot> active = mgr.getActiveLots();

        if (filter.type == FilterType.SELLER) {
            active.removeIf(l -> !l.seller.equals(filter.uuid));
        } else if (filter.type == FilterType.SEARCH) {
            String q = filter.query.toLowerCase();
            active.removeIf(l -> {
                String n = l.item.getType().name().toLowerCase();
                if (l.item.hasItemMeta() && l.item.getItemMeta().hasDisplayName()) {
                    n = ChatColor.stripColor(l.item.getItemMeta().getDisplayName()).toLowerCase();
                }
                return !n.contains(q);
            });
        }

        active = mgr.sort(active, sort);

        int pages = Math.max(1, (active.size() + PER_PAGE - 1) / PER_PAGE);
        page = Math.max(1, Math.min(page, pages));

        String title = color("&8Аукцион (" + page + "/" + pages + ")");
        Inventory inv = Bukkit.createInventory(null, 54, title);

        ItemStack barrier = boughtBarrier();
        for (int i = 0; i < PER_PAGE; i++) inv.setItem(i, barrier);

        int start = (page - 1) * PER_PAGE;
        for (int i = 0; i < PER_PAGE && start + i < active.size(); i++) {
            AuctionManager.Lot lot = active.get(start + i);
            ItemStack display = lot.item.clone();
            ItemMeta meta = display.getItemMeta();
            if (meta == null) meta = Bukkit.getItemFactory().getItemMeta(display.getType());
            if (meta != null) {
                List<String> lore = new ArrayList<>();
                lore.add(color("&fПродавец: &7" + lot.sellerName));
                lore.add(color("&fОсталось: &7" + timeLeft(lot.expireAt)));
                lore.add(color("&fЦена: &6" + format(lot.price) + " монет"));
                lore.add(color("&fЦена за 1 шт: &6" + format(lot.pricePerUnit()) + " монет"));
                lore.add("");
                if (!lot.fullOnly) {
                    lore.add(color("&eЛКМ &7— купить полностью"));
                    lore.add(color("&eПКМ &7— купить поштучно"));
                } else {
                    lore.add(color("&eЛКМ &7— купить полностью (поштучно нельзя)"));
                }
                meta.setLore(lore);
                meta.setDisplayName(color("&6" + displayNameOf(lot.item)));
                display.setItemMeta(meta);
            }
            inv.setItem(i, display);
        }

        inv.setItem(45, makeItem(Material.ENDER_CHEST, color("&aТовары на продаже"), List.of(color("&7Ваши активные лоты"))));
        inv.setItem(46, makeItem(Material.EMERALD, color("&aОбновление аукциона"), List.of(color("&7Обновить список лотов"))));
        inv.setItem(47, makeItem(Material.CHEST, color("&eИстекшие товары"), List.of(color("&7Предметы с истёкшим сроком продажи"))));
        inv.setItem(48, makeItem(Material.GRAY_DYE, color("&7Предыдущая страница"), List.of(color("&7Страница " + (page - 1)))));
        inv.setItem(50, makeItem(Material.LIME_DYE, color("&aСледующая страница"), List.of(color("&7Страница " + (page + 1)))));

        List<String> helpLore = List.of(
                color("&7Чтобы выставить предметы на торги,"),
                color("&7нужно просто написать команду:"),
                color("&e/ah sell <цена>"),
                color(""),
                color("&7Если вы хотите выставить предметы"),
                color("&7без поштучной возможности покупки:"),
                color("&e/ah sell <цена> full"),
                color(""),
                color("&7Чтобы найти нужный предмет"),
                color("&7по названию, пропишите команду:"),
                color("&e/ah search <название>"),
                color(""),
                color("&7Чтобы найти все товары игрока,"),
                color("&7пропишите команду:"),
                color("&e/ah player <никнейм>")
        );
        inv.setItem(51, makeItem(Material.PAPER, color("&bПомощь по системе аукциона"), helpLore));

        List<String> sortLore = new ArrayList<>();
        for (SortMode m : SortMode.values()) {
            if (m == sort) sortLore.add(color("&6" + m.checkLine));
            else sortLore.add(color("&f" + m.bulletLine));
        }
        inv.setItem(52, makeItem(Material.HOPPER, color("&eСортировка"), sortLore));

        p.openInventory(inv);
    }

    public static void openExpired(Player p, AuctionManager mgr) {
        List<ItemStack> items = mgr.getExpired(p.getUniqueId());
        String title = color("&8Истекшие товары (" + items.size() + ")");
        Inventory inv = Bukkit.createInventory(null, 54, title);

        ItemStack barrier = boughtBarrier();
        for (int i = 0; i < 54; i++) inv.setItem(i, barrier);

        for (int i = 0; i < Math.min(45, items.size()); i++) inv.setItem(i, items.get(i));

        inv.setItem(48, makeItem(Material.GRAY_DYE, color("&7Назад"), List.of(color("&7Вернуться в аукцион"))));
        inv.setItem(49, makeItem(Material.CHEST, color("&eЗабрать все"), List.of(color("&7Забрать все истёкшие товары"))));
        p.openInventory(inv);
    }

    public static void openMyLots(Player p, AuctionManager mgr) {
        List<AuctionManager.Lot> lots = mgr.getBySeller(p.getUniqueId());
        String title = color("&8Товары на продаже (" + lots.size() + ")");
        Inventory inv = Bukkit.createInventory(null, 54, title);

        ItemStack barrier = boughtBarrier();
        for (int i = 0; i < 54; i++) inv.setItem(i, barrier);

        for (int i = 0; i < Math.min(45, lots.size()); i++) {
            AuctionManager.Lot lot = lots.get(i);
            ItemStack display = lot.item.clone();
            ItemMeta meta = display.getItemMeta();
            if (meta == null) meta = Bukkit.getItemFactory().getItemMeta(display.getType());
            if (meta != null) {
                meta.setDisplayName(color("&6" + displayNameOf(lot.item)));
                meta.setLore(List.of(
                        color("&fЦена: &6" + format(lot.price) + " монет"),
                        color("&fОсталось: &7" + timeLeft(lot.expireAt)),
                        color(""),
                        color("&cЛКМ &7— снять лот")
                ));
                display.setItemMeta(meta);
            }
            inv.setItem(i, display);
        }

        inv.setItem(48, makeItem(Material.GRAY_DYE, color("&7Назад"), List.of(color("&7Вернуться в аукцион"))));
        p.openInventory(inv);
    }

    private static String displayNameOf(ItemStack item) {
        if (item.hasItemMeta() && item.getItemMeta().hasDisplayName()) {
            return item.getItemMeta().getDisplayName();
        }
        return item.getType().name();
    }

    private static String timeLeft(long expireAt) {
        long ms = Math.max(0, expireAt - System.currentTimeMillis());
        long h = ms / 3_600_000L;
        long m = (ms % 3_600_000L) / 60_000L;
        if (h <= 0 && m <= 0) return "меньше минуты";
        if (h > 0) return h + " ч " + m + " м";
        return m + " м";
    }

    private static String format(double d) {
        if (d == (long) d) return String.valueOf((long) d);
        return String.format("%.1f", d);
    }

    public enum FilterType { NONE, SELLER, SEARCH }

    public static class Filter {
        public final FilterType type;
        public final UUID uuid;
        public final String query;

        public Filter(FilterType type, UUID uuid, String query) {
            this.type = type;
            this.uuid = uuid;
            this.query = query;
        }

        public static Filter none() {
            return new Filter(FilterType.NONE, null, "");
        }
    }
}
