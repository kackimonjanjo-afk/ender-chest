package de.ryze;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.*;

/** /ecsee und /invsee. Ohne OP kann man nur schauen. */
class See implements Listener, CommandExecutor {
    private final RyzeEC plugin;

    See(RyzeEC plugin) {
        this.plugin = plugin;
        // Nur-Ansehen-Fenster von /invsee aktuell halten
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            for (Player p : Bukkit.getOnlinePlayers())
                if (p.getOpenInventory().getTopInventory().getHolder() instanceof View v && v.inventoryView) fill(v);
        }, 10, 10);
    }

    static final class View implements InventoryHolder {
        Inventory inv;
        UUID owner;
        String name;
        boolean inventoryView, edit;
        int page;
        @Override public Inventory getInventory() { return inv; }
    }

    /** Bearbeitet gerade ein OP die Enderchest dieses Spielers? */
    boolean locked(UUID owner, Player except) {
        for (Player p : Bukkit.getOnlinePlayers())
            if (p != except && p.getOpenInventory().getTopInventory().getHolder() instanceof View v
                    && v.edit && v.owner.equals(owner)) return true;
        return false;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] a) {
        if (!(sender instanceof Player p)) return true;
        if (a.length != 1) return false;
        if (cmd.getName().equals("invsee")) {
            Player t = Bukkit.getPlayerExact(a[0]);
            if (t == null) p.sendMessage("§cDer Spieler muss online sein.");
            else if (t == p) p.sendMessage("§cDas ist dein eigenes Inventar.");
            else if (p.isOp()) p.openInventory(t.getInventory()); // OP: direkt bearbeiten
            else {
                View v = new View();
                v.owner = t.getUniqueId();
                v.inventoryView = true;
                v.inv = Bukkit.createInventory(v, 54, "§8Inventar: " + t.getName());
                fill(v);
                p.openInventory(v.inv);
            }
        } else {
            OfflinePlayer t = Bukkit.getOfflinePlayerIfCached(a[0]);
            if (t == null) p.sendMessage("§cSpieler nicht gefunden.");
            else chest(p, t.getUniqueId(), t.getName(), 0);
        }
        return true;
    }

    private void fill(View v) {
        Player t = Bukkit.getPlayer(v.owner);
        if (t == null) return;
        ItemStack[] all = t.getInventory().getContents(); // 0-35 Inventar, 36-39 Ruestung, 40 Nebenhand
        for (int i = 0; i < 54; i++) {
            ItemStack s = i < 36 ? all[i] : i >= 45 && i < 50 ? all[i - 9] : pane();
            v.inv.setItem(i, s == null ? null : s.clone());
        }
    }

    private static ItemStack pane() { return named(Material.GRAY_STAINED_GLASS_PANE, " "); }

    private static ItemStack named(Material m, String name) {
        ItemStack s = new ItemStack(m);
        ItemMeta meta = s.getItemMeta();
        meta.setDisplayName(name);
        s.setItemMeta(meta);
        return s;
    }

    private void chest(Player p, UUID owner, String name, int page) {
        YamlConfiguration yml = plugin.load(owner);
        if (yml == null || !yml.getBoolean("uebernommen")) {
            p.sendMessage("§cDieser Spieler hat seine Enderchest noch nie geöffnet.");
            return;
        }
        Player online = Bukkit.getPlayer(owner);
        // bearbeiten nur als OP und nur, wenn sonst niemand die Kiste offen hat
        boolean inUse = online != null && online != p
                && online.getOpenInventory().getTopInventory().getHolder() != null
                && online.getOpenInventory().getTopInventory().getHolder().getClass().getSimpleName().equals("Page");
        View v = new View();
        v.owner = owner;
        v.name = name;
        v.page = page;
        v.edit = p.isOp() && !inUse && online != p && !locked(owner, p);
        v.inv = Bukkit.createInventory(v, 54, "§8EC: " + name + " " + (page + 1) + "/2" + (v.edit ? "" : " (nur ansehen)"));
        ItemStack[] items = RyzeEC.items(yml);
        for (int i = 0; i < 54; i++) v.inv.setItem(i, i < size(page) ? items[page * 45 + i] : pane());
        v.inv.setItem(page == 0 ? 53 : 45, named(Material.ARROW, page == 0 ? "§eSeite 2" : "§eSeite 1"));
        p.openInventory(v.inv);
    }

    private static int size(int page) { return page == 0 ? 45 : 18; }

    @EventHandler
    public void click(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof View v)) return;
        Player p = (Player) e.getWhoClicked();
        int slot = e.getRawSlot();
        boolean arrow = !v.inventoryView && slot == (v.page == 0 ? 53 : 45);
        boolean allowed = v.edit && p.isOp() && e.getClick() != ClickType.DOUBLE_CLICK
                && (slot < size(v.page) || slot >= 54);
        if (!allowed) e.setCancelled(true);
        if (arrow) Bukkit.getScheduler().runTask(plugin, () -> chest(p, v.owner, v.name, 1 - v.page));
    }

    @EventHandler
    public void drag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof View v
                && (!v.edit || e.getRawSlots().stream().anyMatch(s -> s >= size(v.page) && s < 54)))
            e.setCancelled(true);
    }

    @EventHandler
    public void close(InventoryCloseEvent e) {
        if (!(e.getInventory().getHolder() instanceof View v) || !v.edit) return;
        YamlConfiguration yml = plugin.load(v.owner);
        if (yml == null) return;
        ItemStack[] items = RyzeEC.items(yml);
        for (int i = 0; i < size(v.page); i++) items[v.page * 45 + i] = v.inv.getItem(i);
        plugin.write(v.owner, yml, items);
    }

    // verlaesst der Spieler den Server, offene /invsee Fenster schliessen (sonst Item-Kopien)
    @EventHandler
    public void quit(PlayerQuitEvent e) {
        for (HumanEntity viewer : new ArrayList<>(e.getPlayer().getInventory().getViewers()))
            if (viewer != e.getPlayer()) viewer.closeInventory();
    }
}
