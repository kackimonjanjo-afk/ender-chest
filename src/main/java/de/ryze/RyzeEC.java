package de.ryze;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.*;

/** Eigene Enderchest mit bis zu 7 Reihen, ersetzt die normale. */
public class RyzeEC extends JavaPlugin implements Listener {
    private static final int MAX = 63;

    private See see;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        new File(getDataFolder(), "ec").mkdirs();
        getServer().getPluginManager().registerEvents(this, this);
        see = new See(this);
        getServer().getPluginManager().registerEvents(see, this);
        getCommand("ecsee").setExecutor(see);
        getCommand("invsee").setExecutor(see);
    }

    @Override
    public void onDisable() { closeAll(); }

    private static final class Page implements InventoryHolder {
        Inventory inv;
        int page, offset, storage, rows;
        @Override public Inventory getInventory() { return inv; }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (sender instanceof Player p) open(p, 0);
        return true;
    }

    File file(java.util.UUID id) { File now = new File(getDataFolder(), "ec/" + id + ".yml");
        // Items aus der alten Version (im Spawn-Plugin) uebernehmen
        File before = new File(getDataFolder().getParentFile(), "RyzeSpawn/ec/" + id + ".yml");
        if (!now.exists() && before.exists()) {
            try { java.nio.file.Files.copy(before.toPath(), now.toPath()); }
            catch (java.io.IOException e) { getLogger().severe("Alte Enderchest nicht kopiert: " + e); return before; }
        }
        return now;
    }

    /** null = Datei kaputt, dann nichts oeffnen und nichts ueberschreiben. */
    YamlConfiguration load(java.util.UUID id) {
        YamlConfiguration yml = new YamlConfiguration();
        try {
            if (file(id).exists()) yml.load(file(id));
            return yml;
        } catch (Exception e) {
            getLogger().severe("Enderchest " + id + " nicht lesbar: " + e);
            return null;
        }
    }

    static ItemStack[] items(YamlConfiguration yml) {
        ItemStack[] items = new ItemStack[MAX];
        List<?> list = yml.getList("items", List.of());
        for (int i = 0; i < Math.min(MAX, list.size()); i++)
            if (list.get(i) instanceof ItemStack s) items[i] = s;
        return items;
    }

    boolean write(java.util.UUID id, YamlConfiguration yml, ItemStack[] items) {
        yml.set("items", Arrays.asList(items));
        try { yml.save(file(id)); return true; }
        catch (Exception e) { getLogger().severe("Enderchest nicht gespeichert: " + e); return false; }
    }

    private void open(Player p, int page) {
        if (see.locked(p.getUniqueId(), null)) { p.sendMessage("§cDeine Enderchest wird gerade von einem Admin bearbeitet."); return; }
        YamlConfiguration yml = load(p.getUniqueId());
        if (yml == null) { p.sendMessage("§cDeine Enderchest kann nicht geladen werden."); return; }
        ItemStack[] items = items(yml);
        if (!yml.getBoolean("uebernommen")) { // einmalig: Items aus der normalen Enderchest holen
            ItemStack[] old = p.getEnderChest().getContents();
            int next = 0;
            for (ItemStack s : old) {
                if (s == null) continue;
                while (items[next] != null) next++;
                items[next] = s.clone();
            }
            yml.set("uebernommen", true);
            if (!write(p.getUniqueId(), yml, items)) return;
            p.getEnderChest().clear();
        }
        Page h = new Page();
        h.rows = Math.max(3, Math.min(7, getConfig().getInt("enderchest-reihen", 7)));
        h.page = h.rows == 7 ? page : 0;
        h.offset = h.page * 45;
        h.storage = h.rows < 7 ? h.rows * 9 : h.page == 0 ? 45 : 18;
        h.inv = Bukkit.createInventory(h, h.rows < 7 ? h.storage : h.storage + 9,
                "§5Enderchest" + (h.rows == 7 ? " " + (h.page + 1) + "/2" : ""));
        for (int i = 0; i < h.storage; i++) h.inv.setItem(i, items[h.offset + i]);
        if (h.rows == 7) {
            for (int i = h.storage; i < h.inv.getSize(); i++) h.inv.setItem(i, icon(Material.GRAY_STAINED_GLASS_PANE, " "));
            h.inv.setItem(h.storage + (h.page == 0 ? 8 : 0),
                    icon(Material.ARROW, h.page == 0 ? "§eSeite 2" : "§eSeite 1"));
        }
        p.openInventory(h.inv);
    }

    private static ItemStack icon(Material m, String name) {
        ItemStack s = new ItemStack(m);
        ItemMeta meta = s.getItemMeta();
        meta.setDisplayName(name);
        s.setItemMeta(meta);
        return s;
    }

    // Normale Enderchest (Block oder Befehl eines anderen Plugins) durch unsere ersetzen
    @EventHandler
    public void vanilla(InventoryOpenEvent e) {
        if (!(e.getPlayer() instanceof Player p) || !e.getInventory().equals(p.getEnderChest())) return;
        e.setCancelled(true);
        Bukkit.getScheduler().runTask(this, () -> open(p, 0));
    }

    @EventHandler
    public void click(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Page h) || h.rows < 7) return;
        if (e.getClick() == ClickType.DOUBLE_CLICK) { e.setCancelled(true); return; }
        int slot = e.getRawSlot();
        if (slot < h.storage || slot >= h.inv.getSize()) return;
        e.setCancelled(true);
        if (slot == h.storage + (h.page == 0 ? 8 : 0)) {
            Player p = (Player) e.getWhoClicked();
            Bukkit.getScheduler().runTask(this, () -> open(p, 1 - h.page));
        }
    }

    @EventHandler
    public void drag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof Page h
                && e.getRawSlots().stream().anyMatch(s -> s >= h.storage && s < h.inv.getSize()))
            e.setCancelled(true);
    }

    @EventHandler
    public void close(InventoryCloseEvent e) {
        if (!(e.getInventory().getHolder() instanceof Page h)) return;
        Player p = (Player) e.getPlayer();
        YamlConfiguration yml = load(p.getUniqueId());
        if (yml == null) return;
        ItemStack[] items = items(yml);
        for (int i = 0; i < h.storage; i++) items[h.offset + i] = h.inv.getItem(i);
        write(p.getUniqueId(), yml, items);
    }

    /** Beim Server-Stopp offene Kisten schliessen, damit gespeichert wird. */
    private void closeAll() {
        for (Player p : Bukkit.getOnlinePlayers())
            {
            var holder = p.getOpenInventory().getTopInventory().getHolder();
            if (holder instanceof Page || holder instanceof See.View) p.closeInventory();
        }
    }
}
