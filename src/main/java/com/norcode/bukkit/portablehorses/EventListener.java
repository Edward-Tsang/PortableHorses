package com.norcode.bukkit.portablehorses;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Crafter;
import org.bukkit.block.BlockState;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.entity.AbstractHorse;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockDispenseArmorEvent;
import org.bukkit.event.block.CrafterCraftEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapedRecipe;

import java.util.ArrayList;
import java.util.List;
import java.util.ListIterator;
import java.util.logging.Level;

public class EventListener implements Listener {
	private final PortableHorses plugin;
	private final Saddles saddles;

	public EventListener(PortableHorses plugin) {
		this.plugin = plugin;
		this.saddles = plugin.getSaddles();
	}

	// ---------------------------------------------------------------------
	// Theft and damage prevention
	// ---------------------------------------------------------------------

	@EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
	public void onInventoryOpen(InventoryOpenEvent event) {
		AbstractHorse horse = getHorse(event.getInventory());
		if (horse == null || !plugin.isPortable(horse) || !(event.getPlayer() instanceof Player)) return;
		Player player = (Player) event.getPlayer();
		if (!plugin.canUseHorse(player, horse)) {
			player.sendMessage(plugin.getMsg("not-your-horse"));
			event.setCancelled(true);
		} else {
			plugin.saveOwnerUse(player, horse);
		}
	}

	@EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
	public void onInteractHorse(PlayerInteractEntityEvent event) {
		if (!HorseData.isSupported(event.getRightClicked())) return;
		AbstractHorse horse = (AbstractHorse) event.getRightClicked();
		Player player = event.getPlayer();

		if (plugin.isPortable(horse)) {
			if (!plugin.canUseHorse(player, horse)) {
				event.setCancelled(true);
				if (event.getHand() == EquipmentSlot.HAND) {
					player.sendMessage(plugin.getMsg("not-your-horse"));
				}
				return;
			}
			plugin.saveOwnerUse(player, horse);
		}

		// Right clicking a horse with a saddle puts it on the horse
		ItemStack item = player.getInventory().getItem(event.getHand());
		if (saddles.hasHorse(item)) {
			event.setCancelled(true);
			player.sendMessage(plugin.getMsg("saddle-not-empty"));
		} else if (plugin.isUsableSaddle(item) && HorseData.isEmpty(horse.getInventory().getSaddle())) {
			saddleLater(player, horse);
		}
	}

	@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
	public void onMountHorse(VehicleEnterEvent event) {
		if (!(event.getEntered() instanceof Player) || !HorseData.isSupported(event.getVehicle())) return;
		Player player = (Player) event.getEntered();
		AbstractHorse horse = (AbstractHorse) event.getVehicle();
		if (!plugin.isPortable(horse)) return;
		if (!plugin.canUseHorse(player, horse)) {
			player.sendMessage(plugin.getMsg("not-your-horse"));
			event.setCancelled(true);
		} else {
			plugin.saveOwnerUse(player, horse);
		}
	}

	@EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
	public void onHorseDamage(EntityDamageByEntityEvent event) {
		if (!HorseData.isSupported(event.getEntity())) return;
		AbstractHorse horse = (AbstractHorse) event.getEntity();
		if (!plugin.isPortable(horse)) return;

		Entity damager = event.getDamager();
		if (damager instanceof Projectile && ((Projectile) damager).getShooter() instanceof Entity) {
			damager = (Entity) ((Projectile) damager).getShooter();
		}
		if (!(damager instanceof Player)) return;
		Player player = (Player) damager;

		if (plugin.allowSaddleRemoval && player.isSneaking() && damager == event.getDamager()) {
			// Remove the saddle and 'disenchant' it, the horse stays in the world.
			event.setCancelled(true);
			if (!plugin.canUseHorse(player, horse)) {
				player.sendMessage(plugin.getMsg("not-your-horse"));
				return;
			}
			horse.getInventory().setSaddle(null);
			horse.getWorld().dropItem(horse.getLocation(), plugin.getEmptyPortableHorseSaddle());
		} else if (!plugin.canDamageHorse(player, horse)) {
			event.setCancelled(true);
			player.sendMessage(plugin.getMsg("not-your-horse"));
		}
	}

	@EventHandler(priority = EventPriority.MONITOR)
	public void onPlayerQuit(PlayerQuitEvent event) {
		event.getPlayer().removeMetadata(PortableHorses.OVERRIDE_KEY, plugin);
	}

	// ---------------------------------------------------------------------
	// Spawning a horse from a saddle
	// ---------------------------------------------------------------------

	@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
	public void onClickSaddle(PlayerInteractEvent event) {
		if (event.getAction() != Action.RIGHT_CLICK_BLOCK || !saddles.hasHorse(event.getItem())) return;
		Player player = event.getPlayer();
		if (event.getClickedBlock().getType().isInteractable() && !player.isSneaking()) return;

		event.setCancelled(true);
		if (!player.hasPermission("portablehorses.spawn")) {
			player.sendMessage(plugin.getMsg("no-spawn-permission"));
			return;
		}
		Location location = event.getClickedBlock().getRelative(event.getBlockFace()).getLocation();
		if (!plugin.isValidSpawnLocation(location)) {
			player.sendMessage(plugin.getMsg("no-spawn-space-here"));
			return;
		}
		location.add(0.5, 0, 0.5);
		location.setYaw(player.getLocation().getYaw());

		final ItemStack saddle = event.getItem().clone();
		AbstractHorse horse;
		try {
			final HorseData data = saddles.getHorse(saddle);
			horse = location.getWorld().spawn(location, data.getEntityClass(), h -> {
				data.applyTo(h);
				h.setOwner(player);
				h.getInventory().setSaddle(saddles.createMounted(saddle, h));
				h.setRemoveWhenFarAway(false);
			});
		} catch (InvalidConfigurationException | RuntimeException ex) {
			// The saddle has not been touched yet, so the horse is not lost
			plugin.getLogger().log(Level.SEVERE, "Could not restore the horse of " + player.getName(), ex);
			player.sendMessage(plugin.getMsg("restore-failed"));
			return;
		}
		if (!horse.isValid()) {
			// Another plugin prevented the horse from spawning
			player.sendMessage(plugin.getMsg("no-spawn-permission-here"));
			return;
		}
		player.getInventory().setItem(event.getHand(), null);
		plugin.saveOwnerUse(player, horse);
		plugin.logSpawn(player, horse);
	}

	// ---------------------------------------------------------------------
	// Saddling and unsaddling
	// ---------------------------------------------------------------------

	@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
	public void onHorseInventoryClick(InventoryClickEvent event) {
		Inventory top = event.getView().getTopInventory();
		AbstractHorse horse = getHorse(top);
		if (horse == null || !(event.getWhoClicked() instanceof Player)) return;
		Player player = (Player) event.getWhoClicked();
		int slot = event.getRawSlot();
		ItemStack current = event.getCurrentItem();

		if (event.getAction() == InventoryAction.COLLECT_TO_CURSOR) {
			if (Saddles.isSaddle(event.getCursor())) {
				event.setCancelled(true);
			}
			return;
		}

		if (slot < 0 || slot >= top.getSize()) {
			// The player's own inventory, only shift clicking moves something into the horse
			if (event.getAction() != InventoryAction.MOVE_TO_OTHER_INVENTORY) return;
			boolean unsaddled = HorseData.isEmpty(horse.getInventory().getSaddle());
			if (saddles.hasHorse(current)) {
				if (unsaddled || !canNestSaddle(horse)) {
					event.setCancelled(true);
				}
			} else if (unsaddled && plugin.isUsableSaddle(current)) {
				saddleLater(player, horse);
			}
			return;
		}

		ItemStack incoming = getIncomingItem(event, player);
		if (slot == HorseData.SADDLE_SLOT) {
			if (saddles.hasHorse(incoming)) {
				event.setCancelled(true);
			} else if (saddles.isMounted(current)) {
				if (event.getAction() == InventoryAction.CLONE_STACK) return;
				// Never let the saddle itself move, it is replaced by one that holds the horse
				event.setCancelled(true);
				if (HorseData.isEmpty(incoming)) {
					unsaddleLater(player, horse, event.getClick() == ClickType.DROP
							|| event.getClick() == ClickType.CONTROL_DROP);
				}
			} else if (plugin.isUsableSaddle(incoming)) {
				saddleLater(player, horse);
			}
		} else if (slot >= HorseData.CHEST_START && saddles.hasHorse(incoming) && !canNestSaddle(horse)) {
			event.setCancelled(true);
		}
	}

	@EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
	public void onHorseInventoryDrag(InventoryDragEvent event) {
		Inventory top = event.getView().getTopInventory();
		AbstractHorse horse = getHorse(top);
		if (horse == null || !(event.getWhoClicked() instanceof Player)) return;
		boolean hasHorse = saddles.hasHorse(event.getOldCursor());
		for (int slot : event.getRawSlots()) {
			if (slot == HorseData.SADDLE_SLOT) {
				if (hasHorse) {
					event.setCancelled(true);
				} else if (plugin.isUsableSaddle(event.getOldCursor())) {
					saddleLater((Player) event.getWhoClicked(), horse);
				}
			} else if (slot < top.getSize() && hasHorse && !canNestSaddle(horse)) {
				event.setCancelled(true);
			}
		}
	}

	private ItemStack getIncomingItem(InventoryClickEvent event, Player player) {
		if (event.getClick() == ClickType.NUMBER_KEY) {
			return player.getInventory().getItem(event.getHotbarButton());
		} else if (event.getClick() == ClickType.SWAP_OFFHAND) {
			return player.getInventory().getItemInOffHand();
		}
		return event.getCursor();
	}

	private boolean canNestSaddle(AbstractHorse horse) {
		return plugin.allowNestedSaddles || !plugin.isPortable(horse);
	}

	/** Makes the saddle portable, once the server has put it on the horse. */
	private void saddleLater(Player player, AbstractHorse horse) {
		plugin.getServer().getScheduler().runTask(plugin, () -> {
			if (!horse.isValid()) return;
			ItemStack saddle = horse.getInventory().getSaddle();
			if (saddles.isMounted(saddle) || !plugin.isUsableSaddle(saddle)) return;
			if (plugin.usePermissions && !player.hasPermission("portablehorses.saddle")) {
				if (plugin.requireSpecialSaddle) {
					player.sendMessage(plugin.getMsg("no-saddle-permission"));
				}
				return;
			}
			horse.getInventory().setSaddle(saddles.createMounted(saddle, horse));
			plugin.saveOwnerUse(player, horse);
			plugin.debug(horse + " saddled.");
		});
	}

	/** Stores the horse in its saddle. This waits a tick, as the horse can't be removed while handling a click. */
	private void unsaddleLater(Player player, AbstractHorse horse, boolean drop) {
		if (plugin.usePermissions && !player.hasPermission("portablehorses.unsaddle")) {
			player.sendMessage(plugin.getMsg("no-unsaddle-permission"));
			return;
		}
		plugin.getServer().getScheduler().runTask(plugin, () -> {
			if (player.isOnline() && !player.isDead() && horse.isValid() && !horse.isDead() && plugin.isPortable(horse)) {
				unsaddle(player, horse, drop);
			}
		});
	}

	private void unsaddle(Player player, AbstractHorse horse, boolean drop) {
		if (!horse.getPassengers().isEmpty()) {
			horse.eject();
			if (!horse.getPassengers().isEmpty()) return; // Another plugin kept them on the horse
		}
		// Everyone looking at the chest has to stop before its contents are stored
		for (Player other : plugin.getServer().getOnlinePlayers()) {
			if (horse.equals(getHorse(other.getOpenInventory().getTopInventory()))) {
				other.closeInventory();
			}
		}

		Inventory inventory = horse.getInventory();
		List<ItemStack> toDrop = new ArrayList<>();
		if (!plugin.storeArmor) {
			take(inventory, HorseData.ARMOR_SLOT, toDrop);
		}
		if (!plugin.storeInventory) {
			for (int i = HorseData.CHEST_START; i < inventory.getSize(); i++) {
				take(inventory, i, toDrop);
			}
		}
		for (ItemStack item : toDrop) {
			horse.getWorld().dropItem(horse.getLocation(), item);
		}

		ItemStack stored;
		try {
			stored = saddles.createStored(horse.getInventory().getSaddle(), horse);
		} catch (RuntimeException ex) {
			plugin.getLogger().log(Level.SEVERE, "Could not store the horse of " + player.getName(), ex);
			player.sendMessage(plugin.getMsg("save-failed"));
			return;
		}

		if (horse.isLeashed()) {
			horse.setLeashHolder(null);
			horse.getWorld().dropItem(horse.getLocation(), new ItemStack(Material.LEAD));
		}
		plugin.logDespawn(player, horse);
		inventory.clear();
		horse.remove();

		if (drop) {
			player.getWorld().dropItem(player.getLocation(), stored);
		} else {
			for (ItemStack leftover : player.getInventory().addItem(stored).values()) {
				player.getWorld().dropItem(player.getLocation(), leftover);
			}
		}
		plugin.debug(horse + " unsaddled.");
	}

	private static void take(Inventory inventory, int slot, List<ItemStack> items) {
		ItemStack item = inventory.getItem(slot);
		if (!HorseData.isEmpty(item)) {
			items.add(item.clone());
			inventory.setItem(slot, null);
		}
	}

	// ---------------------------------------------------------------------
	// Saddles that leave a horse, or are used, in any other way
	// ---------------------------------------------------------------------

	@EventHandler(priority = EventPriority.HIGH)
	public void onEntityDeath(EntityDeathEvent event) {
		if (!HorseData.isSupported(event.getEntity())) return;
		ListIterator<ItemStack> drops = event.getDrops().listIterator();
		while (drops.hasNext()) {
			if (saddles.isMounted(drops.next())) {
				drops.set(plugin.getEmptyPortableHorseSaddle());
			}
		}
	}

	/** Resets saddles that were removed with shears. */
	@EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
	public void onItemSpawn(ItemSpawnEvent event) {
		if (saddles.isMounted(event.getEntity().getItemStack())) {
			event.getEntity().setItemStack(plugin.getEmptyPortableHorseSaddle());
		}
	}

	/** Dispensers put saddles on horses, which would lose the stored horse. The saddle is dropped instead. */
	@EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
	public void onDispenseSaddle(BlockDispenseArmorEvent event) {
		if (saddles.hasHorse(event.getItem())) {
			event.setCancelled(true);
		}
	}

	@EventHandler(priority = EventPriority.HIGH)
	public void onPrepareCraft(PrepareItemCraftEvent event) {
		for (ItemStack item : event.getInventory().getMatrix()) {
			if (saddles.hasHorse(item)) {
				event.getInventory().setResult(null);
				return;
			}
		}
		if (event.getRecipe() instanceof ShapedRecipe
				&& ((ShapedRecipe) event.getRecipe()).getKey().equals(plugin.getRecipeKey())
				&& !event.getView().getPlayer().hasPermission("portablehorses.craft-saddle")) {
			event.getInventory().setResult(null);
		}
	}

	@EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
	public void onCrafterCraft(CrafterCraftEvent event) {
		BlockState state = event.getBlock().getState();
		if (!(state instanceof Crafter)) return;
		for (ItemStack item : ((Crafter) state).getInventory().getContents()) {
			if (saddles.hasHorse(item)) {
				event.setCancelled(true);
				return;
			}
		}
	}

	private static AbstractHorse getHorse(Inventory inventory) {
		if (inventory != null && inventory.getHolder() instanceof AbstractHorse) {
			AbstractHorse horse = (AbstractHorse) inventory.getHolder();
			return HorseData.isSupported(horse) ? horse : null;
		}
		return null;
	}
}
