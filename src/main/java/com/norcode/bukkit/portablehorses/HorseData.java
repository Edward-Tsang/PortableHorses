package com.norcode.bukkit.portablehorses;

import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.AbstractHorse;
import org.bukkit.entity.ChestedHorse;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Horse;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Converts a horse to and from the bytes stored inside a saddle, using only the Bukkit API.
 */
public final class HorseData {

	/** Slots of a horse inventory, these are the same for every type of horse. */
	public static final int SADDLE_SLOT = 0;
	public static final int ARMOR_SLOT = 1;
	public static final int CHEST_START = 2;

	private static final Set<EntityType> SUPPORTED_TYPES = EnumSet.of(EntityType.HORSE, EntityType.DONKEY,
			EntityType.MULE, EntityType.SKELETON_HORSE, EntityType.ZOMBIE_HORSE);

	private final YamlConfiguration yaml;
	private final EntityType type;

	private HorseData(YamlConfiguration yaml) throws InvalidConfigurationException {
		this.yaml = yaml;
		try {
			this.type = EntityType.valueOf(yaml.getString("type", ""));
		} catch (IllegalArgumentException ex) {
			throw new InvalidConfigurationException("Unknown horse type: " + yaml.getString("type"));
		}
		if (!SUPPORTED_TYPES.contains(type)) {
			throw new InvalidConfigurationException("Not a horse: " + type);
		}
	}

	public static boolean isSupported(Entity entity) {
		return entity instanceof AbstractHorse && SUPPORTED_TYPES.contains(entity.getType());
	}

	/** Saves everything except the saddle. */
	public static byte[] save(AbstractHorse horse) {
		YamlConfiguration yaml = new YamlConfiguration();
		yaml.set("type", horse.getType().name());
		yaml.set("name", horse.getCustomName());
		yaml.set("name-visible", horse.isCustomNameVisible());
		yaml.set("max-domestication", horse.getMaxDomestication());
		yaml.set("domestication", horse.getDomestication());
		yaml.set("age", horse.getAge());
		saveAttribute(yaml, "max-health", horse, Attribute.MAX_HEALTH);
		saveAttribute(yaml, "speed", horse, Attribute.MOVEMENT_SPEED);
		saveAttribute(yaml, "jump", horse, Attribute.JUMP_STRENGTH);
		yaml.set("health", horse.getHealth());
		yaml.set("tags", new ArrayList<>(horse.getScoreboardTags()));
		yaml.set("effects", new ArrayList<>(horse.getActivePotionEffects()));
		if (horse instanceof Horse) {
			yaml.set("color", ((Horse) horse).getColor().name());
			yaml.set("style", ((Horse) horse).getStyle().name());
		}
		if (horse instanceof ChestedHorse) {
			yaml.set("chest", ((ChestedHorse) horse).isCarryingChest());
		}
		ItemStack[] contents = horse.getInventory().getContents();
		for (int i = ARMOR_SLOT; i < contents.length; i++) {
			if (!isEmpty(contents[i])) {
				yaml.set("items." + i, contents[i]);
			}
		}
		return yaml.saveToString().getBytes(StandardCharsets.UTF_8);
	}

	public static HorseData load(byte[] data) throws InvalidConfigurationException {
		YamlConfiguration yaml = new YamlConfiguration();
		yaml.loadFromString(new String(data, StandardCharsets.UTF_8));
		return new HorseData(yaml);
	}

	public Class<? extends AbstractHorse> getEntityClass() {
		return type.getEntityClass().asSubclass(AbstractHorse.class);
	}

	public void applyTo(AbstractHorse horse) {
		horse.setCustomName(yaml.getString("name"));
		horse.setCustomNameVisible(yaml.getBoolean("name-visible"));
		horse.setMaxDomestication(yaml.getInt("max-domestication", horse.getMaxDomestication()));
		horse.setDomestication(yaml.getInt("domestication", horse.getDomestication()));
		horse.setAge(yaml.getInt("age"));
		applyAttribute("max-health", horse, Attribute.MAX_HEALTH);
		applyAttribute("speed", horse, Attribute.MOVEMENT_SPEED);
		applyAttribute("jump", horse, Attribute.JUMP_STRENGTH);
		if (horse instanceof Horse) {
			((Horse) horse).setColor(Horse.Color.valueOf(yaml.getString("color")));
			((Horse) horse).setStyle(Horse.Style.valueOf(yaml.getString("style")));
		}
		if (horse instanceof ChestedHorse) {
			// This resizes the inventory, so it has to happen before the items are restored
			((ChestedHorse) horse).setCarryingChest(yaml.getBoolean("chest"));
		}
		Inventory inventory = horse.getInventory();
		for (int i = ARMOR_SLOT; i < inventory.getSize(); i++) {
			inventory.setItem(i, yaml.getItemStack("items." + i));
		}
		for (String tag : yaml.getStringList("tags")) {
			horse.addScoreboardTag(tag);
		}
		List<?> effects = yaml.getList("effects", new ArrayList<>());
		for (Object effect : effects) {
			if (effect instanceof PotionEffect) {
				horse.addPotionEffect((PotionEffect) effect);
			}
		}
		// Last, because the maximum depends on the attributes and effects above
		double maxHealth = horse.getAttribute(Attribute.MAX_HEALTH).getValue();
		horse.setHealth(Math.max(1, Math.min(yaml.getDouble("health", maxHealth), maxHealth)));
	}

	private static void saveAttribute(YamlConfiguration yaml, String key, AbstractHorse horse, Attribute attribute) {
		AttributeInstance instance = horse.getAttribute(attribute);
		if (instance != null) {
			yaml.set(key, instance.getBaseValue());
		}
	}

	private void applyAttribute(String key, AbstractHorse horse, Attribute attribute) {
		AttributeInstance instance = horse.getAttribute(attribute);
		if (instance != null && yaml.contains(key)) {
			instance.setBaseValue(yaml.getDouble(key));
		}
	}

	public static boolean isEmpty(ItemStack item) {
		return item == null || item.getType().isAir() || item.getAmount() <= 0;
	}
}
