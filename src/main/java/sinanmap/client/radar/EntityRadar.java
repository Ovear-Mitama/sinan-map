package sinanmap.client.radar;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import org.joml.Matrix3x2fStack;

import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import sinanmap.client.map.data.ClientChunkColorProvider;
import sinanmap.common.SinanConstants;
import sinanmap.common.hud.MinimapSettings;
import sinanmap.common.hud.ScreenRect;

public final class EntityRadar {

	private static final int MAX_ENTITIES = 256;

	private static final double MAX_VERTICAL_DISTANCE = 24.0;

	private static final double HEIGHT_SAME_LEVEL = 4.0;

	private static final float MIN_HEIGHT_ALPHA = 0.65F;

	private static final float MIN_HEIGHT_BRIGHTNESS = 0.75F;

	private boolean heightIndicator = true;

	private MinimapSettings.RadarIconMode iconMode = MinimapSettings.RadarIconMode.ALL;

	private static final double ITEM_ICON_SIZE = 16.0;

	private static final int ICON_HALF = 8;

	private static final int INNER = ICON_HALF * 2;

	private static final int DOT_OUTLINE = 0xE014141A;

	private static double radarIconSize() {
		double guiScale = Math.max(1.0, Minecraft.getInstance().getWindow().getGuiScale());
		return ICON_GUI_PIXELS * Math.pow(ICON_REFERENCE_GUI_SCALE / guiScale, ICON_FOLLOW_EXPONENT);
	}

	private static final double ICON_GUI_PIXELS = 7.2;

	private static final double ICON_REFERENCE_GUI_SCALE = 2.0;

	private static final double ICON_FOLLOW_EXPONENT = 0.44;

	private static final float SMALL_ENTITY_MIN_METRIC = 0.75F;

	private static final float SMALL_ENTITY_TINY_METRIC = 0.2F;

	private static final float SMALL_ICON_MIN_SCALE = 0.70F;

	private static final int MAX_VARIANTS_PER_TYPE = 32;

	private static final class TypeAvatars {

		private final Map<MobHeadKey, Avatar> byKey = new HashMap<>();
		private Avatar overflow;

		private Avatar get(MobHeadKey key) {
			Avatar cached = this.byKey.get(key);
			return cached != null ? cached : this.overflow;
		}

		private void put(MobHeadKey snapshot, Avatar avatar) {
			if (this.byKey.size() < MAX_VARIANTS_PER_TYPE) {
				this.byKey.put(snapshot, avatar);
			} else {
				this.overflow = avatar;
			}
		}
	}

	private final Map<EntityType<?>, TypeAvatars> avatars = new HashMap<>();

	private final Map<Item, Avatar> itemAvatars = new HashMap<>();

	private final Map<EntityType<?>, Avatar> markerAvatars = new HashMap<>();

	private final Entity[] nearest = new Entity[MAX_ENTITIES];
	private final double[] nearestDistSqr = new double[MAX_ENTITIES];
	private int count;

	private record Avatar(MobHeads.Head head, ItemStack itemIcon, int color, float iconScale) {

		boolean hasHead() {
			return head != null;
		}

		boolean hasItemIcon() {
			return itemIcon != null;
		}
	}

	public void refresh(ClientLevel level, LocalPlayer player, MinimapSettings settings) {
		count = 0;
		if (!settings.entityRadarEnabled()) {
			return;
		}
		heightIndicator = settings.entityRadarHeightIndicator();
		iconMode = settings.radarIconMode();
		double radius = settings.entityRadarRadius();
		double radiusSqr = radius * radius;
		double playerX = player.getX();
		double playerY = player.getY();
		double playerZ = player.getZ();
		boolean hostileOnly = settings.entityRadarHostileOnly();
		for (Entity entity : level.entitiesForRendering()) {
			if (entity == player || !entity.isAlive()) {
				continue;
			}
			if (iconMode == MinimapSettings.RadarIconMode.PLAYERS && !(entity instanceof Player)) {
				continue;
			}
			boolean item = entity instanceof ItemEntity;
			if (!item && !(entity instanceof LivingEntity) && !isMarkerEntity(entity)) {
				continue;
			}
			if (hostileOnly && iconMode != MinimapSettings.RadarIconMode.PLAYERS) {
				if (entity.getType().getCategory() != MobCategory.MONSTER) {
					continue;
				}
			}
			if (Math.abs(entity.getY() - playerY) > MAX_VERTICAL_DISTANCE) {
				continue;
			}
			double dx = entity.getX() - playerX;
			double dz = entity.getZ() - playerZ;
			double distSqr = dx * dx + dz * dz;
			if (distSqr > radiusSqr) {
				continue;
			}
			insert(entity, distSqr);
		}
		sortByHeightForDrawing();
	}

	public static void registerPumpHook() {
		LevelRenderEvents.END_EXTRACTION.register(context -> MobHeads.pump());
	}

	private void insert(Entity entity, double distSqr) {
		int limit = count < MAX_ENTITIES ? count : MAX_ENTITIES - 1;
		if (count == MAX_ENTITIES && distSqr >= nearestDistSqr[limit]) {
			return;
		}
		int i = limit;
		while (i > 0 && nearestDistSqr[i - 1] > distSqr) {
			nearestDistSqr[i] = nearestDistSqr[i - 1];
			nearest[i] = nearest[i - 1];
			i--;
		}
		nearestDistSqr[i] = distSqr;
		nearest[i] = entity;
		if (count < MAX_ENTITIES) {
			count++;
		}
	}

	private void sortByHeightForDrawing() {
		for (int i = 1; i < count; i++) {
			Entity entity = nearest[i];
			double y = entity.getY();
			int j = i - 1;
			while (j >= 0 && nearest[j].getY() > y) {
				nearest[j + 1] = nearest[j];
				j--;
			}
			nearest[j + 1] = entity;
		}
	}

	public void drawOnMinimap(GuiGraphicsExtractor graphics, ScreenRect rect, float rotation,
			double playerX, double playerY, double playerZ, double scale) {
		if (count == 0) {
			return;
		}
		double iconSize = radarIconSize();
		double radians = Math.toRadians(rotation);
		double cos = Math.cos(radians);
		double sin = Math.sin(radians);
		double centerX = rect.x() + rect.width() / 2.0;
		double centerY = rect.y() + rect.height() / 2.0;
		double margin = iconSize / 2.0 + 1.0;
		boolean clampToEdge = Minecraft.getInstance().options.keyPlayerList.isDown();
		graphics.enableScissor(rect.x(), rect.y(), rect.right(), rect.bottom());
		for (int i = 0; i < count; i++) {
			Entity entity = nearest[i];
			double dx = entity.getX() - playerX;
			double dz = entity.getZ() - playerZ;
			double x = centerX + (dx * cos - dz * sin) * scale;
			double y = centerY + (dx * sin + dz * cos) * scale;
			if (x < rect.x() - margin || x > rect.right() + margin
					|| y < rect.y() - margin || y > rect.bottom() + margin) {
				if (!clampToEdge) {
					continue;
				}
				x = Math.clamp(x, rect.x() + margin, rect.right() - margin);
				y = Math.clamp(y, rect.y() + margin, rect.bottom() - margin);
			}
			drawIcon(graphics, entity, x, y, iconSize, playerY, PURPLE_MARKER_BOX_RATIO);
		}
		graphics.disableScissor();
	}

	public void drawOnWorldMap(GuiGraphicsExtractor graphics, int screenWidth, int screenHeight,
			double originGuiX, double originGuiZ, double originWorldX, double originWorldZ,
			double perGui, double playerY) {
		if (count == 0) {
			return;
		}
		double iconSize = radarIconSize();
		double margin = iconSize / 2.0 + 1.0;
		for (int i = 0; i < count; i++) {
			Entity entity = nearest[i];
			double x = originGuiX + (entity.getX() - originWorldX) / perGui;
			double y = originGuiZ + (entity.getZ() - originWorldZ) / perGui;
			if (x < -margin || x > screenWidth + margin || y < -margin || y > screenHeight + margin) {
				continue;
			}
			drawIcon(graphics, entity, x, y, iconSize, playerY, PURPLE_MARKER_BOX_RATIO);
		}
	}

	private void drawIcon(GuiGraphicsExtractor graphics, Entity entity, double x, double y,
			double size, double playerY, double markerBoxRatio) {
		float alpha = 1.0F;
		float brightness = 1.0F;
		if (heightIndicator) {
			double dy = entity.getY() - playerY;
			double span = MAX_VERTICAL_DISTANCE - HEIGHT_SAME_LEVEL;
			if (dy > HEIGHT_SAME_LEVEL) {
				float t = (float) Math.min(1.0, (dy - HEIGHT_SAME_LEVEL) / span);
				alpha = 1.0F - (1.0F - MIN_HEIGHT_ALPHA) * t;
			} else if (dy < -HEIGHT_SAME_LEVEL) {
				float t = (float) Math.min(1.0, (-dy - HEIGHT_SAME_LEVEL) / span);
				brightness = 1.0F - (1.0F - MIN_HEIGHT_BRIGHTNESS) * t;
			}
		}

		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		double deviceScale = Minecraft.getInstance().getWindow().getGuiScale();
		pose.translate((float) (Math.round(x * deviceScale) / deviceScale),
				(float) (Math.round(y * deviceScale) / deviceScale));

		if (iconMode == MinimapSettings.RadarIconMode.DIAMOND) {
			pose.scale((float) (size / ITEM_ICON_SIZE), (float) (size / ITEM_ICON_SIZE));
			int color = isMarkerEntity(entity) ? MARKER_PURPLE : unknownMarkerColor(entity.getType());
			if (isMarkerEntity(entity)) {
				drawPurpleDiamond(graphics, fadeColor(color, brightness, alpha),
						size / ITEM_ICON_SIZE, size * markerBoxRatio);
			} else {
				drawDiamond(graphics, fadeColor(color, brightness, alpha), DIAMOND_MODE_ICON_SIZE);
			}
		} else if (iconMode == MinimapSettings.RadarIconMode.PLAYERS) {
			pose.scale((float) (size / ITEM_ICON_SIZE), (float) (size / ITEM_ICON_SIZE));
			drawPlayerFace(graphics, (Player) entity, brightness, alpha);
		} else {
			Avatar avatar = entity instanceof ItemEntity item ? avatarForItem(item) : avatarFor(entity);
			if (avatar == null) {
				pose.popMatrix();
				return;
			}
			pose.scale((float) (size * avatar.iconScale() / ITEM_ICON_SIZE),
					(float) (size * avatar.iconScale() / ITEM_ICON_SIZE));
			if (avatar.hasHead()) {
				drawHead(graphics, avatar.head(), brightness, alpha);
			} else if (avatar.hasItemIcon()) {
				pose.pushMatrix();
				pose.scale(ITEM_ICON_SCALE, ITEM_ICON_SCALE);
				drawItem(graphics, avatar.itemIcon());
				pose.popMatrix();
			} else {
				if (isMarkerEntity(entity)) {
					drawPurpleDiamond(graphics, fadeColor(avatar.color(), brightness, alpha),
							size * avatar.iconScale() / ITEM_ICON_SIZE, size * markerBoxRatio);
				} else {
					drawDiamond(graphics, fadeColor(avatar.color(), brightness, alpha), MARKER_DIAMOND_SIZE);
				}
			}
		}
		if (heightIndicator) {
			drawHeightIndicator(graphics, entity.getY() - playerY, backdropColorOf(entity));
		}
		pose.popMatrix();
	}

	private static void drawPlayerFace(GuiGraphicsExtractor graphics, Player player,
			float brightness, float alpha) {
		int color = fadeColor(0xFFFFFFFF, brightness, alpha);
		Identifier skin = skinTextureOf(player);
		if (skin != null) {
			graphics.blit(RenderPipelines.GUI_TEXTURED, skin, -ICON_HALF, -ICON_HALF,
					8.0F, 8.0F, INNER, INNER, 8, 8, 64, 64, color);
		} else {
			graphics.fill(-ICON_HALF, -ICON_HALF, ICON_HALF, ICON_HALF,
					fadeColor(0xFF3B3B46, brightness, alpha));
		}
	}

	private static Identifier skinTextureOf(Player player) {
		ClientPacketListener connection = Minecraft.getInstance().getConnection();
		if (connection == null) {
			return null;
		}
		PlayerInfo info = connection.getPlayerInfo(player.getUUID());
		return info == null ? null : info.getSkin().body().texturePath();
	}

	private static void drawItem(GuiGraphicsExtractor graphics, ItemStack stack) {
		graphics.item(stack, -ICON_HALF, -ICON_HALF);
	}

	private static void drawHeightIndicator(GuiGraphicsExtractor graphics, double dy, int backdrop) {
		boolean dark = isBrightColor(backdrop);
		Identifier texture;
		if (dy > HEIGHT_SAME_LEVEL) {
			texture = dark ? HEIGHT_UP_DARK_TEXTURE : HEIGHT_UP_TEXTURE;
		} else if (dy < -HEIGHT_SAME_LEVEL) {
			texture = dark ? HEIGHT_DOWN_DARK_TEXTURE : HEIGHT_DOWN_TEXTURE;
		} else {
			return;
		}
		int size = HEIGHT_INDICATOR_SIZE;
		int x = ICON_HALF - size + HEIGHT_INDICATOR_OFFSET;
		int y = ICON_HALF - size + HEIGHT_INDICATOR_OFFSET;
		graphics.blitSprite(RenderPipelines.GUI_TEXTURED, texture, x, y, size, size, 0xFFFFFFFF);
	}

	private static final int BRIGHT_LUMA_THRESHOLD = 140;

	private static final float SKY_DARKEN_MAX = 11.0F;

	private static final float RAIN_DIM = 0.55F;

	private static final int SURFACE_SCAN_DEPTH = 3;

	private static final BlockPos.MutableBlockPos backdropPos = new BlockPos.MutableBlockPos();

	private static int backdropColorOf(Entity entity) {
		var level = entity.level();
		BlockPos feet = entity.blockPosition();
		BlockPos top = level.getHeightmapPos(Heightmap.Types.WORLD_SURFACE, feet);
		if (top.getY() < feet.getY() - SURFACE_SCAN_DEPTH) {
			top = feet;
		}
		int base = 0;
		for (int i = 0; i <= SURFACE_SCAN_DEPTH; i++) {
			backdropPos.set(top.getX(), top.getY() - i, top.getZ());
			BlockState state = level.getBlockState(backdropPos);
			if (!state.isAir() && !ClientChunkColorProvider.isSurfaceDecoration(state)
					&& !state.is(BlockTags.FLOWERS)) {
				base = state.getMapColor(level, backdropPos).col;
				break;
			}
		}
		float dim = 1.0F - Math.clamp(level.getSkyDarken() / SKY_DARKEN_MAX, 0.0F, 0.9F);
		if (level.isRaining() || level.isThundering()) {
			dim *= RAIN_DIM;
		}
		int r = (int) (((base >> 16) & 0xFF) * dim);
		int g = (int) (((base >> 8) & 0xFF) * dim);
		int b = (int) ((base & 0xFF) * dim);
		return 0xFF000000 | (r << 16) | (g << 8) | b;
	}

	private static boolean isBrightColor(int argb) {
		int r = (argb >> 16) & 0xFF;
		int g = (argb >> 8) & 0xFF;
		int b = argb & 0xFF;
		return (r * 299 + g * 587 + b * 114) / 1000 > BRIGHT_LUMA_THRESHOLD;
	}

	private static final Identifier HEIGHT_UP_TEXTURE =
			Identifier.fromNamespaceAndPath(SinanConstants.MOD_ID, "height_up");
	private static final Identifier HEIGHT_DOWN_TEXTURE =
			Identifier.fromNamespaceAndPath(SinanConstants.MOD_ID, "height_down");
	private static final Identifier HEIGHT_UP_DARK_TEXTURE =
			Identifier.fromNamespaceAndPath(SinanConstants.MOD_ID, "height_up_dark");
	private static final Identifier HEIGHT_DOWN_DARK_TEXTURE =
			Identifier.fromNamespaceAndPath(SinanConstants.MOD_ID, "height_down_dark");
	private static final int HEIGHT_INDICATOR_SIZE = 7;

	private static final int HEIGHT_INDICATOR_OFFSET = 1;

	private static void drawHead(GuiGraphicsExtractor graphics, MobHeads.Head head, float brightness, float alpha) {
		int texWidth = head.width();
		int texHeight = head.height();
		float aspect = (float) texWidth / texHeight;
		int width;
		int height;
		if (aspect >= 1.0F) {
			width = INNER;
			height = Math.max(1, Math.round(INNER / aspect));
		} else {
			height = INNER;
			width = Math.max(1, Math.round(INNER * aspect));
		}
		int left = -width / 2;
		int top = -height / 2;
		graphics.blit(RenderPipelines.GUI_TEXTURED, head.texture(), left, top, 0.0F, 0.0F,
				width, height, texWidth, texHeight, texWidth, texHeight,
				fadeColor(0xFFFFFFFF, brightness, alpha));
	}

	private static float iconScaleFor(EntityType<?> type, boolean baby) {
		if (isFish(type)) {
			return baby ? FISH_ICON_SCALE * BABY_ICON_SCALE : FISH_ICON_SCALE;
		}
		float metric = type.getWidth() * type.getHeight();
		float scale = 1.0F;
		if (metric < SMALL_ENTITY_MIN_METRIC) {
			float t = (metric - SMALL_ENTITY_TINY_METRIC) / (SMALL_ENTITY_MIN_METRIC - SMALL_ENTITY_TINY_METRIC);
			t = Math.clamp(t, 0.0F, 1.0F);
			scale = SMALL_ICON_MIN_SCALE + (1.0F - SMALL_ICON_MIN_SCALE) * t;
		}
		scale *= extraSmallFactor(type);
		if (isSmallBirdOrBeast(type)) {
			scale *= SMALL_BIRD_BEAST_ICON_SCALE;
		}
		if (isHorseFamily(type)) {
			scale *= HORSE_ICON_SCALE;
		}
		if (isFarmAnimal(type)) {
			scale *= FARM_ANIMAL_ICON_SCALE;
		}
		if (type == EntityType.SHEEP) {
			scale *= SHEEP_ICON_SCALE;
		}
		if (type == EntityType.PHANTOM) {
			scale = PHANTOM_ICON_SCALE;
		}
		if (type == EntityType.GUARDIAN || type == EntityType.ELDER_GUARDIAN) {
			scale = GUARDIAN_ICON_SCALE;
		}
		if (type == EntityType.WARDEN) {
			scale = WARDEN_ICON_SCALE;
		}
		if (type == EntityType.WITCH) {
			scale = WITCH_ICON_SCALE;
		}
		if (type == EntityType.RABBIT) {
			scale *= RABBIT_ICON_SCALE;
		}
		return baby ? scale * BABY_ICON_SCALE : scale;
	}

	private static final float GUARDIAN_ICON_SCALE = 0.95F;

	private static final float PHANTOM_ICON_SCALE = 1.2F;

	private static final float WARDEN_ICON_SCALE = 2.1F;

	private static final float WITCH_ICON_SCALE = 1.7F;

	private static final float RABBIT_ICON_SCALE = 0.7F;

	private static final float HORSE_ICON_SCALE = 0.8F;

	private static boolean isHorseFamily(EntityType<?> type) {
		return type == EntityType.HORSE || type == EntityType.DONKEY || type == EntityType.MULE
				|| type == EntityType.SKELETON_HORSE || type == EntityType.ZOMBIE_HORSE;
	}

	private static final float FARM_ANIMAL_ICON_SCALE = 0.85F;

	private static boolean isFarmAnimal(EntityType<?> type) {
		return type == EntityType.COW || type == EntityType.PIG
				|| type == EntityType.SHEEP || type == EntityType.MOOSHROOM;
	}

	private static final float SHEEP_ICON_SCALE = 0.85F;

	private static final float FISH_ICON_SCALE = 0.95F;

	private static boolean isFish(EntityType<?> type) {
		return type == EntityType.COD || type == EntityType.SALMON
				|| type == EntityType.PUFFERFISH || type == EntityType.TROPICAL_FISH;
	}

	private static float extraSmallFactor(EntityType<?> type) {
		if (type == EntityType.PARROT || type == EntityType.BAT) {
			return 0.75F;
		}
		if (type == EntityType.BEE) {
			return 0.88F;
		}
		return 1.0F;
	}

	private static final float SMALL_BIRD_BEAST_ICON_SCALE = 0.85F;

	private static boolean isSmallBirdOrBeast(EntityType<?> type) {
		return type == EntityType.CHICKEN || type == EntityType.CAT || type == EntityType.OCELOT
				|| type == EntityType.FOX || type == EntityType.WOLF
				|| type == EntityType.PARROT || type == EntityType.BAT;
	}

	private static final float BABY_ICON_SCALE = 0.82F;

	private static final float ITEM_ICON_SCALE = 0.75F;

	private static boolean isMarkerEntity(Entity entity) {
		return entity instanceof Projectile || entity instanceof PrimedTnt;
	}

	private static final int MARKER_PURPLE = 0xFFC060FF;

	private static final int MARKER_FRIENDLY = 0xFFFFD23F;

	private static final int MARKER_HOSTILE = 0xFFFF5A5A;

	private static int unknownMarkerColor(EntityType<?> type) {
		return type.getCategory() == MobCategory.MONSTER ? MARKER_HOSTILE : MARKER_FRIENDLY;
	}

	private Avatar markerAvatarFor(EntityType<?> type) {
		Avatar cached = markerAvatars.get(type);
		if (cached == null) {
			cached = new Avatar(null, null, MARKER_PURPLE, 1.0F);
			markerAvatars.put(type, cached);
		}
		return cached;
	}

	private static int fadeColor(int argb, float brightness, float alpha) {
		int a = (int) (((argb >>> 24) & 0xFF) * alpha);
		int r = (int) (((argb >>> 16) & 0xFF) * brightness);
		int g = (int) (((argb >>> 8) & 0xFF) * brightness);
		int b = (int) ((argb & 0xFF) * brightness);
		return a << 24 | r << 16 | g << 8 | b;
	}

	private Avatar avatarFor(Entity entity) {
		EntityType<?> type = entity.getType();
		if (!(entity instanceof LivingEntity living)) {
			return markerAvatarFor(type);
		}
		MobHeadKey key = MobHeadKey.of(living);
		TypeAvatars holder = avatars.get(type);
		if (holder != null) {
			Avatar cached = holder.get(key);
			if (cached != null) {
				return cached;
			}
		}
		Avatar created;
		try {
			created = buildAvatar(type, living, key);
		} catch (RuntimeException e) {
			created = new Avatar(null, null, unknownMarkerColor(type), 1.0F);
		}
		if (created == null) {
			return null;
		}
		if (holder == null) {
			holder = new TypeAvatars();
			avatars.put(type, holder);
		}
		holder.put(key.copy(), created);
		return created;
	}

	private Avatar avatarForItem(ItemEntity entity) {
		Item item = entity.getItem().getItem();
		Avatar cached = itemAvatars.get(item);
		if (cached != null) {
			return cached;
		}
		Avatar created = new Avatar(null, itemIcon(entity.getItem()), 0, 1.0F);
		itemAvatars.put(item, created);
		return created;
	}

	private static ItemStack itemIcon(ItemStack stack) {
		return stack.copy();
	}

	private static Avatar buildAvatar(EntityType<?> type, LivingEntity entity, MobHeadKey key) {
		float iconScale = iconScaleFor(type, entity.isBaby());
		boolean small = iconScale < 1.0F;
		MobHeads.Resolution resolution = MobHeads.resolve(entity, key);
		if (resolution.head() != null) {
			return new Avatar(resolution.head(), null, 0, iconScale);
		}
		if (resolution.pending()) {
			return null;
		}
		if (small) {
			return new Avatar(null, null, unknownMarkerColor(type), iconScale);
		}
		Optional<Holder<Item>> egg = SpawnEggItem.byId(type);
		if (egg.isPresent()) {
			return new Avatar(null, itemIcon(new ItemStack(egg.get())), 0, 1.0F);
		}
		return new Avatar(null, null, unknownMarkerColor(type), 1.0F);
	}

	private static void drawDiamond(GuiGraphicsExtractor graphics, int color, int size) {
		drawDiamondRows(graphics, size, DOT_OUTLINE);
		drawDiamondRows(graphics, Math.max(1, size - 2), color);
	}

	private static void drawPurpleDiamond(GuiGraphicsExtractor graphics, int color,
			double iconGuiPerUnit, double targetGui) {
		double guiScale = Math.max(1.0, Minecraft.getInstance().getWindow().getGuiScale());
		int device = Math.max(1, (int) Math.round(targetGui * guiScale));
		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		pose.scale((float) (1.0 / (iconGuiPerUnit * guiScale)));
		drawDiamond(graphics, color, device);
		pose.popMatrix();
	}

	private static void drawDiamondRows(GuiGraphicsExtractor graphics, int size, int color) {
		if (size <= 0) {
			return;
		}
		int oddSize = size % 2 == 0 ? size + 1 : size;
		int center = (oddSize - 1) / 2;
		for (int row = 0; row < oddSize; row++) {
			int distance = Math.abs(row - center);
			int width = oddSize - 2 * distance;
			int left = -width / 2;
			int y = row - center;
			graphics.fill(left, y, left + width, y + 1, color);
		}
	}

	@SuppressWarnings("unused")
	private static final Identifier MARKER_DIAMOND_TEXTURE =
			Identifier.fromNamespaceAndPath(SinanConstants.MOD_ID, "marker_diamond");

	private static final int MARKER_DIAMOND_SIZE = 6;

	private static final double PURPLE_MARKER_BOX_RATIO = 0.5;

	private static final int DIAMOND_MODE_ICON_SIZE = 10;
}
