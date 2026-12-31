package com.norcode.bukkit.portablehorses;

import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.entity.AbstractHorse;
import org.bukkit.entity.Horse;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Reads and writes the state of portable horse saddles.
 *
 * A saddle is either empty, on a horse ("mounted"), or holding a stored horse. The horse is only written to the
 * saddle at the moment it is removed from the world, so a saddle that leaves a horse in any other way (shears,
 * death, another plugin) can never be used to duplicate it.
 */
public class Saddles {

	public static final String DISPLAY_NAME = "Portable Horse";
	private static final String EMPTY = "empty";
	private static final String MOUNTED = "mounted";

	/** The largest horse that can be stored, larger items may disconnect players. */
	static final int MAX_DATA_SIZE = 1024 * 1024;

	private final NamespacedKey stateKey;
	private final NamespacedKey horseKey;

	public Saddles(Plugin plugin) {
		this.stateKey = new NamespacedKey(plugin, "saddle");
		this.horseKey = new NamespacedKey(plugin, "horse");
	}

	/** Whether this saddle holds a stored horse. */
	public boolean hasHorse(ItemStack item) {
		return isSaddle(item) && item.hasItemMeta()
				&& item.getItemMeta().getPersistentDataContainer().has(horseKey, PersistentDataType.BYTE_ARRAY);
	}

	/** Whether this saddle was made portable by putting it on a horse. */
	public boolean isMounted(ItemStack item) {
		return MOUNTED.equals(getState(item));
	}

	/** Whether this saddle is a crafted portable horse saddle, without a stored horse. */
	public boolean isSpecialEmpty(ItemStack item) {
		return getState(item) != null && !hasHorse(item);
	}

	public ItemStack createSpecialEmpty() {
		ItemStack saddle = new ItemStack(Material.SADDLE);
		ItemMeta meta = saddle.getItemMeta();
		meta.setDisplayName(DISPLAY_NAME);
		meta.setLore(Arrays.asList(EMPTY));
		meta.setEnchantmentGlintOverride(true);
		meta.getPersistentDataContainer().set(stateKey, PersistentDataType.STRING, EMPTY);
		saddle.setItemMeta(meta);
		return saddle;
	}

	/** Creates the saddle worn by a portable horse. */
	public ItemStack createMounted(ItemStack saddle, AbstractHorse horse) {
		return describe(saddle, horse, null);
	}

	/**
	 * Creates a saddle that holds the given horse.
	 * @throws IllegalStateException if the horse and its items are too large to store
	 */
	public ItemStack createStored(ItemStack saddle, AbstractHorse horse) {
		byte[] data = HorseData.save(horse);
		if (data.length > MAX_DATA_SIZE) {
			throw new IllegalStateException("Horse is too large to store: " + data.length + " bytes");
		}
		return describe(saddle, horse, data);
	}

	public HorseData getHorse(ItemStack saddle) throws InvalidConfigurationException {
		return HorseData.load(saddle.getItemMeta().getPersistentDataContainer()
				.get(horseKey, PersistentDataType.BYTE_ARRAY));
	}

	private ItemStack describe(ItemStack original, AbstractHorse horse, byte[] data) {
		ItemStack saddle = original.clone();
		saddle.setAmount(1);
		ItemMeta meta = saddle.getItemMeta();
		String name = horse.getCustomName();
		meta.setDisplayName(name == null ? DISPLAY_NAME : name);
		meta.setEnchantmentGlintOverride(true);

		DecimalFormat format = new DecimalFormat("0.##");
		List<String> lore = new ArrayList<>();
		lore.add(ChatColor.WHITE + "" + ChatColor.BOLD + friendlyName(horse.getType().name()));
		if (horse instanceof Horse) {
			Horse h = (Horse) horse;
			String appearance = friendlyName(h.getColor().name());
			if (h.getStyle() != Horse.Style.NONE) {
				appearance += "/" + friendlyName(h.getStyle().name());
			}
			lore.add(ChatColor.WHITE + "" + ChatColor.BOLD + appearance);
		}
		lore.add(ChatColor.WHITE + "HP: " + ChatColor.GRAY + format.format(horse.getHealth())
				+ ChatColor.WHITE + "/" + ChatColor.GRAY
				+ format.format(horse.getAttribute(Attribute.MAX_HEALTH).getValue()));
		lore.add(ChatColor.WHITE + "Jump: " + ChatColor.GRAY + format.format(horse.getJumpStrength() * 5.1D));
		lore.add(ChatColor.WHITE + "Speed: " + ChatColor.GRAY
				+ format.format(horse.getAttribute(Attribute.MOVEMENT_SPEED).getBaseValue() * 30.0D));
		meta.setLore(lore);

		PersistentDataContainer container = meta.getPersistentDataContainer();
		if (data == null) {
			container.set(stateKey, PersistentDataType.STRING, MOUNTED);
			container.remove(horseKey);
		} else {
			container.remove(stateKey);
			container.set(horseKey, PersistentDataType.BYTE_ARRAY, data);
		}
		saddle.setItemMeta(meta);
		return saddle;
	}

	private String getState(ItemStack item) {
		if (!isSaddle(item) || !item.hasItemMeta()) {
			return null;
		}
		return item.getItemMeta().getPersistentDataContainer().get(stateKey, PersistentDataType.STRING);
	}

	public static boolean isSaddle(ItemStack item) {
		return item != null && item.getType() == Material.SADDLE;
	}

	static String friendlyName(String constant) {
		String name = constant.replace('_', ' ').toLowerCase(Locale.ROOT);
		return Character.toUpperCase(name.charAt(0)) + name.substring(1);
	}
}
