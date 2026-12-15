package ru.example.auction;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.*;

public class AuctionManager {

    public static final long DURATION_MS = 24L * 60L * 60L * 1000L; // 24 часа

    public static class Lot {
        public UUID id;
        public UUID seller;
        public String sellerName;
        public ItemStack item;
        public double price;
        public long created;
        public long expireAt;
        public boolean fullOnly;
        public boolean bought = false;

        public Lot(UUID id, UUID seller, String sellerName, ItemStack item, double price, boolean fullOnly) {
            this.id = id;
            this.seller = seller;
            this.sellerName = sellerName;
            this.item = item;
            this.price = price;
            this.fullOnly = fullOnly;
            this.created = System.currentTimeMillis();
            this.expireAt = this.created + DURATION_MS;
        }

        public boolean isExpired() {
            return System.currentTimeMillis() >= expireAt;
        }

        public double pricePerUnit() {
            return Math.ceil(price / Math.max(1, item.getAmount()));
        }
    }

    private final JavaPlugin plugin;
    private final File file;
    private final Map<UUID, Lot> lots = new LinkedHashMap<>();
    private final Map<UUID, List<ItemStack>> expired = new HashMap<>();

    public AuctionManager(JavaPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "auction.yml");
        load();
    }

    public List<Lot> getActiveLots() {
        List<Lot> result = new ArrayList<>();
        Iterator<Map.Entry<UUID, Lot>> it = lots.entrySet().iterator();
        while (it.hasNext()) {
            Lot lot = it.next().getValue();
            if (lot.isExpired()) {
                it.remove();
                expired.computeIfAbsent(lot.seller, k -> new ArrayList<>()).add(lot.item);
            } else {
                result.add(lot);
            }
        }
        save();
        return result;
    }

    public void cleanBought() {
        lots.entrySet().removeIf(e -> e.getValue().bought);
        save();
    }

    public List<Lot> sort(List<Lot> list, SortMode mode) {
        Comparator<Lot> cmp = switch (mode) {
            case CHEAPEST_FIRST -> Comparator.comparingDouble(l -> l.price);
            case MOST_EXPENSIVE_FIRST -> Comparator.comparingDouble((Lot l) -> l.price).reversed();
            case CHEAPEST_PER_UNIT -> Comparator.comparingDouble(Lot::pricePerUnit);
            case MOST_EXPENSIVE_PER_UNIT -> Comparator.comparingDouble(Lot::pricePerUnit).reversed();
            case NEWEST_FIRST -> Comparator.comparingLong((Lot l) -> l.created).reversed();
            case OLDEST_FIRST -> Comparator.comparingLong(l -> l.created);
        };
        List<Lot> copy = new ArrayList<>(list);
        copy.sort(cmp);
        return copy;
    }

    public List<Lot> getBySeller(UUID uuid) {
        List<Lot> res = new ArrayList<>();
        for (Lot l : getActiveLots()) if (l.seller.equals(uuid)) res.add(l);
        return res;
    }

    public List<ItemStack> getExpired(UUID uuid) {
        getActiveLots();
        return new ArrayList<>(expired.getOrDefault(uuid, Collections.emptyList()));
    }

    public void takeExpired(UUID uuid, ItemStack item) {
        List<ItemStack> list = expired.get(uuid);
        if (list != null) {
            list.remove(item);
            if (list.isEmpty()) expired.remove(uuid);
        }
        save();
    }

    public void add(Lot lot) {
        lots.put(lot.id, lot);
        save();
    }

    public Lot remove(UUID id) {
        Lot l = lots.remove(id);
        save();
        return l;
    }

    public void save() {
        YamlConfiguration yml = new YamlConfiguration();
        for (Lot lot : lots.values()) {
            if (lot.bought) continue; // купленные не сохраняем
            String p = "lots." + lot.id;
            yml.set(p + ".seller", lot.seller.toString());
            yml.set(p + ".sellerName", lot.sellerName);
            yml.set(p + ".item", lot.item);
            yml.set(p + ".price", lot.price);
            yml.set(p + ".created", lot.created);
            yml.set(p + ".expireAt", lot.expireAt);
            yml.set(p + ".fullOnly", lot.fullOnly);
        }
        for (Map.Entry<UUID, List<ItemStack>> e : expired.entrySet()) {
            yml.set("expired." + e.getKey(), e.getValue());
        }
        try {
            plugin.getDataFolder().mkdirs();
            yml.save(file);
        } catch (IOException ex) {
            plugin.getLogger().warning("Ошибка сохранения auction.yml: " + ex.getMessage());
        }
    }

    public void load() {
        lots.clear();
        expired.clear();
        if (!file.exists()) return;

        YamlConfiguration yml = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection sec = yml.getConfigurationSection("lots");
        if (sec != null) {
            for (String key : sec.getKeys(false)) {
                try {
                    UUID id = UUID.fromString(key);
                    UUID seller = UUID.fromString(sec.getString(key + ".seller"));
                    String sellerName = sec.getString(key + ".sellerName", "Unknown");
                    ItemStack item = sec.getItemStack(key + ".item");
                    if (item == null || item.getType() == Material.AIR) continue;
                    double price = sec.getDouble(key + ".price");
                    long created = sec.getLong(key + ".created");
                    long expireAt = sec.getLong(key + ".expireAt");
                    boolean fullOnly = sec.getBoolean(key + ".fullOnly", false);

                    Lot lot = new Lot(id, seller, sellerName, item, price, fullOnly);
                    lot.created = created;
                    lot.expireAt = expireAt;
                    lots.put(id, lot);
                } catch (Exception ignored) {}
            }
        }

        ConfigurationSection expSec = yml.getConfigurationSection("expired");
        if (expSec != null) {
            for (String key : expSec.getKeys(false)) {
                try {
                    UUID uuid = UUID.fromString(key);
                    List<ItemStack> items = new ArrayList<>();
                    for (Object o : expSec.getList(key, Collections.emptyList())) {
                        if (o instanceof ItemStack st && st.getType() != Material.AIR) items.add(st);
                    }
                    if (!items.isEmpty()) expired.put(uuid, items);
                } catch (Exception ignored) {}
            }
        }
    }
}
