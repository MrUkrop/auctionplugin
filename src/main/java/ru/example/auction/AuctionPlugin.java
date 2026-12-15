package ru.example.auction;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class AuctionPlugin extends JavaPlugin implements Listener, TabExecutor {

    private final Map<UUID, SortMode> sortModes = new ConcurrentHashMap<>();
    private final Map<UUID, Integer> pages = new ConcurrentHashMap<>();
    private final Map<UUID, AuctionGui.Filter> filters = new ConcurrentHashMap<>();

    private Economy econ;
    private AuctionManager manager;

    @Override
    public void onEnable() {
        if (Bukkit.getPluginManager().getPlugin("Vault") != null) {
            RegisteredServiceProvider<Economy> rsp = getServer().getServicesManager().getRegistration(Economy.class);
            if (rsp != null) econ = rsp.getProvider();
        }
        if (econ == null) getLogger().warning("Vault/Economy не найден — покупки работать не будут!");

        manager = new AuctionManager(this);
        Bukkit.getPluginManager().registerEvents(this, this);
        Objects.requireNonNull(getCommand("ah")).setExecutor(this);

        getLogger().info("AuctionPlugin включён.");
    }

    @Override
    public void onDisable() {
        if (manager != null) manager.save();
    }

    private String color(String s) {
        return ChatColor.translateAlternateColorCodes('&', s);
    }

    private SortMode sortOf(Player p) {
        return sortModes.getOrDefault(p.getUniqueId(), SortMode.CHEAPEST_FIRST);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) {
            sender.sendMessage("Только для игроков.");
            return true;
        }

        if (args.length >= 1) {
            String sub = args[0].toLowerCase();
            if (sub.equals("sell")) {
                if (args.length < 2) {
                    p.sendMessage(color("&cИспользование: /ah sell <цена> [full]"));
                    return true;
                }
                boolean full = args.length >= 3 && args[2].equalsIgnoreCase("full");
                sell(p, args[1], full);
                return true;
            }
            if (sub.equals("search")) {
                if (args.length < 2) {
                    p.sendMessage(color("&cИспользование: /ah search <название>"));
                    return true;
                }
                StringBuilder sb = new StringBuilder();
                for (int i = 1; i < args.length; i++) sb.append(args[i]).append(" ");
                AuctionGui.Filter f = new AuctionGui.Filter(AuctionGui.FilterType.SEARCH, null, sb.toString().trim());
                filters.put(p.getUniqueId(), f);
                pages.put(p.getUniqueId(), 1);
                AuctionGui.open(p, manager, sortOf(p), 1, f);
                return true;
            }
            if (sub.equals("player")) {
                if (args.length < 2) {
                    p.sendMessage(color("&cИспользование: /ah player <ник>"));
                    return true;
                }
                UUID target = null;
                for (var op : Bukkit.getOfflinePlayers()) {
                    if (op.getName() != null && op.getName().equalsIgnoreCase(args[1])) {
                        target = op.getUniqueId();
                        break;
                    }
                }
                if (target == null) {
                    p.sendMessage(color("&cИгрок не найден."));
                    return true;
                }
                AuctionGui.Filter f = new AuctionGui.Filter(AuctionGui.FilterType.SELLER, target, "");
                filters.put(p.getUniqueId(), f);
                pages.put(p.getUniqueId(), 1);
                AuctionGui.open(p, manager, sortOf(p), 1, f);
                return true;
            }
        }

        // При открытии главного аукциона очищаем ранее купленные лоты
        manager.cleanBought();

        AuctionGui.Filter none = AuctionGui.Filter.none();
        filters.put(p.getUniqueId(), none);
        pages.put(p.getUniqueId(), 1);
        AuctionGui.open(p, manager, sortOf(p), 1, none);
        return true;
    }

    private void sell(Player p, String priceArg, boolean full) {
        if (econ == null) { p.sendMessage(color("&cЭкономика недоступна.")); return; }
        double price;
        try { price = Double.parseDouble(priceArg); }
        catch (NumberFormatException e) { p.sendMessage(color("&cНекорректная цена.")); return; }
        if (price <= 0) { p.sendMessage(color("&cЦена должна быть больше 0.")); return; }

        ItemStack hand = p.getInventory().getItemInMainHand();
        if (hand == null || hand.getType().isAir()) { p.sendMessage(color("&cВозьмите предмет в руку.")); return; }

        AuctionManager.Lot lot = new AuctionManager.Lot(UUID.randomUUID(), p.getUniqueId(), p.getName(), hand.clone(), price, full);
        manager.add(lot);
        p.getInventory().setItemInMainHand(null);
        p.sendMessage(color("&aЛот выставлен за " + price + " монет на 24 часа." + (full ? " (только целиком)" : "")));
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;
        String title = e.getView().getTitle();

        if (title.startsWith(color("&8Аукцион"))) {
            e.setCancelled(true);
            handleAuctionClick(p, e.getRawSlot(), e.getClick());
        } else if (title.startsWith(color("&8Истекшие товары"))) {
            e.setCancelled(true);
            handleExpiredClick(p, e.getRawSlot());
        } else if (title.startsWith(color("&8Товары на продаже"))) {
            e.setCancelled(true);
            handleMyLotsClick(p, e.getRawSlot());
        }
    }

    private void handleAuctionClick(Player p, int raw, ClickType click) {
        if (raw < 0 || raw >= 54) return;

        if (raw < 45) {
            int page = pages.getOrDefault(p.getUniqueId(), 1);
            AuctionGui.Filter filter = filters.getOrDefault(p.getUniqueId(), AuctionGui.Filter.none());
            List<AuctionManager.Lot> active = manager.getActiveLots();

            if (filter.type == AuctionGui.FilterType.SELLER) {
                active.removeIf(l -> !l.seller.equals(filter.uuid));
            } else if (filter.type == AuctionGui.FilterType.SEARCH) {
                String q = filter.query.toLowerCase();
                active.removeIf(l -> {
                    String n = l.item.getType().name().toLowerCase();
                    if (l.item.hasItemMeta() && l.item.getItemMeta().hasDisplayName()) {
                        n = ChatColor.stripColor(l.item.getItemMeta().getDisplayName()).toLowerCase();
                    }
                    return !n.contains(q);
                });
            }
            active = manager.sort(active, sortOf(p));
            int index = (page - 1) * AuctionGui.PER_PAGE + raw;
            if (index >= active.size()) return;

            AuctionManager.Lot lot = active.get(index);
            if (lot.bought) return; // уже куплен, ничего не делаем

            if (lot.seller.equals(p.getUniqueId())) {
                p.sendMessage(color("&cЭто ваш лот."));
                return;
            }
            if (econ == null) { p.sendMessage(color("&cЭкономика недоступна.")); return; }

            int amountToBuy;
            double priceToPay;

            if (click == ClickType.RIGHT) {
                if (lot.fullOnly) {
                    p.sendMessage(color("&cЭтот лот продаётся только целиком."));
                    return;
                }
                amountToBuy = 1;
                priceToPay = lot.pricePerUnit();
            } else {
                amountToBuy = lot.item.getAmount();
                priceToPay = lot.price;
            }

            if (econ.getBalance(p) < priceToPay) {
                p.sendMessage(color("&cНедостаточно монет."));
                return;
            }

            econ.withdrawPlayer(p, priceToPay);
            econ.depositPlayer(Bukkit.getOfflinePlayer(lot.seller), priceToPay);

            if (amountToBuy >= lot.item.getAmount()) {
                p.getInventory().addItem(lot.item.clone());
                lot.bought = true; // помечаем купленным, барьер отрисуется
                manager.save();
            } else {
                ItemStack one = lot.item.clone();
                one.setAmount(1);
                p.getInventory().addItem(one);
                lot.item.setAmount(lot.item.getAmount() - 1);
                manager.save();
            }

            p.sendMessage(color("&aПокупка совершена за " + priceToPay + " монет."));
            AuctionGui.open(p, manager, sortOf(p), page, filter);
            return;
        }

        switch (raw) {
            case 45 -> AuctionGui.openMyLots(p, manager);
            case 46 -> {
                manager.cleanBought();
                int page = pages.getOrDefault(p.getUniqueId(), 1);
                AuctionGui.Filter filter = filters.getOrDefault(p.getUniqueId(), AuctionGui.Filter.none());
                AuctionGui.open(p, manager, sortOf(p), page, filter);
            }
            case 47 -> AuctionGui.openExpired(p, manager);
            case 48 -> {
                int page = Math.max(1, pages.getOrDefault(p.getUniqueId(), 1) - 1);
                pages.put(p.getUniqueId(), page);
                AuctionGui.Filter filter = filters.getOrDefault(p.getUniqueId(), AuctionGui.Filter.none());
                AuctionGui.open(p, manager, sortOf(p), page, filter);
            }
            case 50 -> {
                int page = pages.getOrDefault(p.getUniqueId(), 1) + 1;
                pages.put(p.getUniqueId(), page);
                AuctionGui.Filter filter = filters.getOrDefault(p.getUniqueId(), AuctionGui.Filter.none());
                AuctionGui.open(p, manager, sortOf(p), page, filter);
            }
            case 52 -> {
                sortModes.put(p.getUniqueId(), sortOf(p).next());
                int page = pages.getOrDefault(p.getUniqueId(), 1);
                AuctionGui.Filter filter = filters.getOrDefault(p.getUniqueId(), AuctionGui.Filter.none());
                AuctionGui.open(p, manager, sortOf(p), page, filter);
            }
            default -> {}
        }
    }

    private void handleExpiredClick(Player p, int raw) {
        if (raw == 48) {
            AuctionGui.Filter filter = filters.getOrDefault(p.getUniqueId(), AuctionGui.Filter.none());
            int page = pages.getOrDefault(p.getUniqueId(), 1);
            AuctionGui.open(p, manager, sortOf(p), page, filter);
            return;
        }
        if (raw == 49) {
            List<ItemStack> items = manager.getExpired(p.getUniqueId());
            for (ItemStack it : items) {
                p.getInventory().addItem(it.clone());
                manager.takeExpired(p.getUniqueId(), it);
            }
            if (items.isEmpty()) p.sendMessage(color("&cИстёкших товаров нет."));
            else p.sendMessage(color("&aЗабрано истёкших товаров: " + items.size()));
            AuctionGui.openExpired(p, manager);
            return;
        }
        if (raw >= 0 && raw < 45) {
            List<ItemStack> items = manager.getExpired(p.getUniqueId());
            if (raw < items.size()) {
                ItemStack it = items.get(raw);
                p.getInventory().addItem(it.clone());
                manager.takeExpired(p.getUniqueId(), it);
                p.sendMessage(color("&aТовар возвращён."));
                AuctionGui.openExpired(p, manager);
            }
        }
    }

    private void handleMyLotsClick(Player p, int raw) {
        if (raw == 48) {
            AuctionGui.Filter filter = filters.getOrDefault(p.getUniqueId(), AuctionGui.Filter.none());
            int page = pages.getOrDefault(p.getUniqueId(), 1);
            AuctionGui.open(p, manager, sortOf(p), page, filter);
            return;
        }
        if (raw >= 0 && raw < 45) {
            List<AuctionManager.Lot> lots = manager.getBySeller(p.getUniqueId());
            if (raw < lots.size()) {
                AuctionManager.Lot lot = lots.get(raw);
                p.getInventory().addItem(lot.item.clone());
                manager.remove(lot.id);
                p.sendMessage(color("&aЛот снят с продажи."));
                AuctionGui.openMyLots(p, manager);
            }
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return Collections.emptyList();
    }
}
