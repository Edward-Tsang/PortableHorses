package com.norcode.bukkit.portablehorses;

import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.AbstractHorse;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.logging.FileHandler;
import java.util.logging.Formatter;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class PortableHorses extends JavaPlugin {

	static final String OVERRIDE_KEY = "portablehorses-override-owner";

	private Map<String, MessageFormat> cachedMessages = new HashMap<String, MessageFormat>();

	private static EnumSet<BlockFace> surroundingEight = EnumSet.of(
			BlockFace.NORTH, BlockFace.NORTH_EAST, BlockFace.EAST, BlockFace.SOUTH_EAST,
			BlockFace.SOUTH, BlockFace.SOUTH_WEST, BlockFace.WEST, BlockFace.NORTH_WEST);

	private Saddles saddles;
	private NamespacedKey recipeKey;
	private NamespacedKey lastUseKey;
	private long expiryMillis = TimeUnit.DAYS.toMillis(90);
	public boolean debugMode = false;
    public boolean usePermissions = true;
    public boolean storeArmor = true;
    public boolean storeInventory = true;
    public boolean allowNestedSaddles = false;
    public boolean requireSpecialSaddle = false;
    public boolean craftSpecialSaddle = false;
    public boolean allowSaddleRemoval = true;
	public boolean preventHorseTheft = false;
	public boolean preventHorseDamage = false;
	private ConfigAccessor messagesConfig = null;
	private boolean logSpawns = false;
	private boolean requireClearing = true;
	private FileHandler logFileHandler = null;
	private Logger spawnLogger = Logger.getLogger("PortableHorses");

	public Saddles getSaddles() {
		return saddles;
	}

	public NamespacedKey getRecipeKey() {
		return recipeKey;
	}

    @Override
    public void onEnable() {
		this.saddles = new Saddles(this);
		this.recipeKey = new NamespacedKey(this, "portable_horse_saddle");
		this.lastUseKey = new NamespacedKey(this, "last_owner_use");
		this.messagesConfig = new ConfigAccessor(this, "messages.yml");
		this.messagesConfig.saveDefaultConfig();
		this.messagesConfig.getConfig().options().copyDefaults(true);
		this.messagesConfig.saveConfig();
		saveDefaultConfig();
        getConfig().options().copyDefaults(true);
        saveConfig();
		getServer().getPluginManager().registerEvents(new EventListener(this), this);
	}

	@Override
	public void onDisable() {
		if (logFileHandler != null) {
			spawnLogger.removeHandler(logFileHandler);
			logFileHandler.close();
			logFileHandler = null;
		}
	}

    @Override
    public void reloadConfig() {
        super.reloadConfig();
        this.usePermissions = getConfig().getBoolean("use-permissions", true);
        this.debugMode = getConfig().getBoolean("debug", false);
        this.storeArmor = getConfig().getBoolean("store-armor", true);
        this.storeInventory = getConfig().getBoolean("store-inventory", true);
        this.allowNestedSaddles = getConfig().getBoolean("allow-nested-saddles", false);
        this.requireSpecialSaddle = getConfig().getBoolean("require-special-saddle", false);
        this.craftSpecialSaddle = getConfig().getBoolean("craft-special-saddle", false);
        this.allowSaddleRemoval = getConfig().getBoolean("allow-saddle-removal", true);
		this.preventHorseTheft = getConfig().getBoolean("prevent-horse-theft", false);
		this.preventHorseDamage = getConfig().getBoolean("prevent-horse-damage", false);
		this.requireClearing = getConfig().getBoolean("require-clearing-to-spawn", true);
		this.expiryMillis = timeDeltaToMillis(getConfig().getString("theft-prevention-expiry", "90d"));
		this.messagesConfig.reloadConfig();

		if (logSpawns && !getConfig().getBoolean("log-spawns", false)) {
			if (logFileHandler != null) {
				logFileHandler.flush();
				logFileHandler.close();
				spawnLogger.removeHandler(logFileHandler);
				logFileHandler = null;
			}
		} else if (getConfig().getBoolean("log-spawns", false) && !logSpawns) {
			try {
				logFileHandler = new FileHandler(new File(getDataFolder(), "spawn.log").getAbsolutePath());
				Formatter sformatter = new LogFormatter();
				logFileHandler.setFormatter(sformatter);
				spawnLogger.addHandler(logFileHandler);
			} catch (IOException e) {
				getLogger().warning("Failed to initialize spawn log @ " + new File(getDataFolder(), "spawn.log"));
				logFileHandler = null;
			}
		}
		this.logSpawns = logFileHandler != null && getConfig().getBoolean("log-spawns", false);
		this.cachedMessages.clear();
		// Add or remove the crafting recipe for the special saddle as necessary.
		getServer().removeRecipe(recipeKey);
		if (craftSpecialSaddle) {
			ShapedRecipe recipe = new ShapedRecipe(recipeKey, getEmptyPortableHorseSaddle());
			recipe.shape("PPP", "PSP", "PPP");
			recipe.setIngredient('P', getCraftingSupplement());
			recipe.setIngredient('S', Material.SADDLE);
			getServer().addRecipe(recipe);
		}
	}

    public void debug(String s) {
        if (debugMode) {
            getLogger().info(s);
        }
    }

	/** Whether this horse can be stored in the saddle it is wearing. */
	public boolean isPortable(AbstractHorse horse) {
		return saddles.isMounted(horse.getInventory().getSaddle());
	}

	public boolean canDamageHorse(Player player, AbstractHorse horse) {
		return !preventHorseDamage || hasAccess(player, horse);
	}

	public boolean canUseHorse(Player player, AbstractHorse horse) {
		return !preventHorseTheft || hasAccess(player, horse);
	}

	private boolean hasAccess(Player player, AbstractHorse horse) {
		return !isPortable(horse) || isOwner(player, horse) || isAdminMode(player)
				|| System.currentTimeMillis() - getLastOwnerInteraction(horse) > expiryMillis;
	}

	private boolean isOwner(Player player, AbstractHorse horse) {
		return horse.getOwner() != null && player.getUniqueId().equals(horse.getOwner().getUniqueId());
	}

	public long getLastOwnerInteraction(AbstractHorse horse) {
		Long time = horse.getPersistentDataContainer().get(lastUseKey, PersistentDataType.LONG);
		return time == null ? 0 : time;
	}

	/** Remembers when the owner last used this horse. Does nothing for other players. */
	public void saveOwnerUse(Player player, AbstractHorse horse) {
		if (isOwner(player, horse)) {
			horse.getPersistentDataContainer().set(lastUseKey, PersistentDataType.LONG, System.currentTimeMillis());
		}
	}

	private boolean isAdminMode(Player player) {
		return player.hasPermission("portablehorses.admin") && player.hasMetadata(OVERRIDE_KEY);
	}

	public ItemStack getEmptyPortableHorseSaddle() {
		return requireSpecialSaddle ? saddles.createSpecialEmpty() : new ItemStack(Material.SADDLE);
	}

	/** Whether putting this saddle on a horse makes the horse portable. */
	public boolean isUsableSaddle(ItemStack item) {
		if (requireSpecialSaddle) {
			return saddles.isSpecialEmpty(item);
		}
		return Saddles.isSaddle(item) && !saddles.hasHorse(item);
	}

	public boolean isValidSpawnLocation(Location spawnLoc) {
		Block b = spawnLoc.getBlock();
		boolean fits = (!b.getType().isSolid() &&
				!b.getRelative(BlockFace.UP).getType().isSolid());
		if (!requireClearing) {
			return fits;
		} else if (fits) {
			// we need at least 3x2x3
			for (BlockFace dir: surroundingEight) {
				if (b.getRelative(dir).getType().isSolid()) {
					return false;
				}
			}
			b = b.getRelative(BlockFace.UP);
			for (BlockFace dir: surroundingEight) {
				if (b.getRelative(dir).getType().isSolid()) {
					return false;
				}
			}
			return true;
		}
		return false;
	}

	public Material getCraftingSupplement() {
		String name = getConfig().getString("recipe-extra-item", "ENDER_PEARL");
		Material material = Material.matchMaterial(name);
		if (material == null || !material.isItem() || material.isAir()) {
			getLogger().warning("Unknown recipe-extra-item '" + name + "', using ENDER_PEARL instead.");
			return Material.ENDER_PEARL;
		}
		return material;
	}

	private static Pattern TIMEDELTA_PATTERN = Pattern.compile("(\\d+)\\s?(ms|d|h|m|s)", Pattern.CASE_INSENSITIVE);

	public static long timeDeltaToMillis(String s) {
		Matcher m = TIMEDELTA_PATTERN.matcher(s);
		long millis = 0;
		TimeUnit unit;
		while (m.find()) {
			if (m.group(2).toLowerCase().equals("d")) {
				unit = TimeUnit.DAYS;
			} else if (m.group(2).toLowerCase().equals("h")) {
				unit = TimeUnit.HOURS;
			} else if (m.group(2).toLowerCase().equals("m")) {
				unit = TimeUnit.MINUTES;
			} else if (m.group(2).toLowerCase().equals("s")) {
				unit = TimeUnit.SECONDS;
			} else if (m.group(2).toLowerCase().equals("ms")) {
				unit = TimeUnit.MILLISECONDS;
			} else {
				continue;
			}
			millis += unit.toMillis(Long.parseLong(m.group(1)));
		}
		return millis;
	}

	@Override
	public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
		if (args.length > 0 && args[0].equalsIgnoreCase("override")) {
			long ticks = 20*60;
			if (args.length > 1) {
				try {
					ticks = timeDeltaToMillis(String.join("", Arrays.copyOfRange(args, 1, args.length))) / 50;
					if (ticks < 5 * 20) {
						sender.sendMessage(getMsg("min-override-time"));
						return true;
					}
				} catch (IllegalArgumentException ex) {
					sender.sendMessage(getMsg("expecting-number", args[1]));
					return true;
				}
			}
			if (!(sender instanceof Player)) {
				sender.sendMessage(getMsg("no-console"));
				return true;
			}
			final Player p = (Player) sender;

			p.setMetadata(OVERRIDE_KEY, new FixedMetadataValue(this, System.currentTimeMillis()));
			sender.sendMessage(getMsg("override-enabled"));
			getServer().getScheduler().runTaskLater(this, new Runnable() {
				@Override
				public void run() {
					if (p.isOnline()) {
						p.removeMetadata(OVERRIDE_KEY, PortableHorses.this);
						p.sendMessage(getMsg("override-disabled"));
					}
				}
			}, ticks);
			return true;
		} else if (args.length > 0 && args[0].equalsIgnoreCase("reloadconfig")) {
			reloadConfig();
			sender.sendMessage(getMsg("config-reloaded"));
			return true;
		}
		return false;
	}

	@Override
	public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
		List<String> results = new ArrayList<String>();
		if (args.length == 1) {
			if ("override".startsWith(args[0].toLowerCase())) {
				results.add("override");
			}
			if ("reloadconfig".startsWith(args[0].toLowerCase())) {
				results.add("reloadconfig");
			}
		}
		return results;
	}

	public String getMsg(String key, Object... vars) {
		MessageFormat msg = cachedMessages.get(key);
		if (msg == null) {
			String tpl = null;
			tpl = messagesConfig.getConfig().getString(key, null);
			if (tpl == null) {
				tpl = key;
				if (vars.length > 0) {
					tpl += "[";
					for (int i=0;i<vars.length;i++) {
						tpl += "{" + i + "},";
					}
					if (tpl.endsWith(",")) {
						tpl = tpl.substring(0, tpl.length()-1);
					}
				}
			}
			msg = new MessageFormat(tpl);
			cachedMessages.put(key, msg);
		}
		return ChatColor.translateAlternateColorCodes('&', cachedMessages.get(key).format(vars));
	}

	public void logSpawn(Player player, AbstractHorse horse) {
		if (logSpawns) {
			Location l = horse.getLocation();
			spawnLogger.info(player.getName() + " spawned a PortableHorse at " + l.getWorld().getName() + " X:" + l.getX() + ", Y: " + l.getY() + ", Z: " + l.getZ());
		}
	}

	public void logDespawn(Player player, AbstractHorse horse) {
		if (logSpawns) {
			Location l = horse.getLocation();
			spawnLogger.info(player.getName() + " despawned a PortableHorse at " + l.getWorld().getName() + " X:" + l.getX() + ", Y: " + l.getY() + ", Z: " + l.getZ());
		}
	}

	public static final class LogFormatter extends Formatter {

		private static final String LINE_SEPARATOR = System.getProperty("line.separator");

		@Override
		public String format(LogRecord record) {
			StringBuilder sb = new StringBuilder();

			sb.append(new Date(record.getMillis()))
					.append(" ")
					.append(record.getLevel().getLocalizedName())
					.append(": ")
					.append(formatMessage(record))
					.append(LINE_SEPARATOR);

			if (record.getThrown() != null) {
				try {
					StringWriter sw = new StringWriter();
					PrintWriter pw = new PrintWriter(sw);
					record.getThrown().printStackTrace(pw);
					pw.close();
					sb.append(sw.toString());
				} catch (Exception ex) {
					// ignore
				}
			}

			return sb.toString();
		}
	}
}
