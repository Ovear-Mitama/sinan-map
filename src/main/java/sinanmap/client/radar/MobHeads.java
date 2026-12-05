package sinanmap.client.radar;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.AddressMode;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.vertex.PoseStack;

import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HeadedModel;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartNames;
import net.minecraft.client.model.monster.dragon.EnderDragonModel;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.EnderDragonRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import sinanmap.common.SinanConstants;

final class MobHeads {

	private static final Logger LOGGER = LoggerFactory.getLogger(SinanConstants.MOD_ID);

	private static boolean warnedFailure;

	static final boolean DUMP_ENABLED =
			Boolean.parseBoolean(System.getProperty("sinanmap.mobhead.dump", "false"));

	private static boolean warnedDump;

	static final int ICON_LONG_SIDE = 32;

	private static final String DUMP_DIRECTORY = "mobhead_dump";

	record Head(Identifier texture, int width, int height) {
	}

	record Resolution(Head head, boolean pending) {

		static final Resolution PENDING = new Resolution(null, true);

		static final Resolution FAILED = new Resolution(null, false);
	}

	private static final Set<EntityType<?>> WHOLE_ENTITY = Set.of(
			EntityType.COD, EntityType.DOLPHIN, EntityType.NAUTILUS, EntityType.ZOMBIE_NAUTILUS,
			EntityType.GUARDIAN, EntityType.ELDER_GUARDIAN,
			EntityType.HORSE, EntityType.DONKEY, EntityType.MULE,
			EntityType.SKELETON_HORSE, EntityType.ZOMBIE_HORSE,
			EntityType.MAGMA_CUBE, EntityType.PARROT, EntityType.PHANTOM, EntityType.PUFFERFISH,
			EntityType.SALMON, EntityType.SLIME, EntityType.TADPOLE, EntityType.TROPICAL_FISH);

	static boolean frameOnHead(EntityType<?> type) {
		return type == EntityType.DOLPHIN
				|| type == EntityType.HORSE || type == EntityType.DONKEY || type == EntityType.MULE
				|| type == EntityType.SKELETON_HORSE || type == EntityType.ZOMBIE_HORSE;
	}

	static boolean frameWholeRegion(EntityType<?> type) {
		if (type == EntityType.CAMEL || type == EntityType.CAMEL_HUSK) {
			return true;
		}
		return type == EntityType.PIGLIN || type == EntityType.PIGLIN_BRUTE
				|| type == EntityType.ZOMBIFIED_PIGLIN || type == EntityType.WARDEN
				|| type == EntityType.COPPER_GOLEM
				|| type == EntityType.HOGLIN || type == EntityType.ZOGLIN
				|| type == EntityType.GOAT
				|| type == EntityType.WITCH || type == EntityType.BOGGED;
	}

	static boolean trimNeck(EntityType<?> type) {
		return type == EntityType.CAMEL || type == EntityType.CAMEL_HUSK;
	}

	private static final Map<EntityType<?>, String[]> HIDDEN_PARTS = Map.of(
			EntityType.HAPPY_GHAST, new String[]{
					"tentacle0", "tentacle1", "tentacle2", "tentacle3", "tentacle4",
					"tentacle5", "tentacle6", "tentacle7", "tentacle8"},
			EntityType.PUFFERFISH, new String[]{"left_eye", "right_eye"});

	static List<ModelPart> hideExcluded(EntityType<?> type, ModelPart region) {
		String[] names = HIDDEN_PARTS.get(type);
		if (names == null) {
			return List.of();
		}
		List<ModelPart> hidden = new ArrayList<>();
		for (String name : names) {
			ModelPart child = region.hasChild(name) ? region.getChild(name) : null;
			if (child != null && child.visible) {
				child.visible = false;
				hidden.add(child);
			}
		}
		return hidden;
	}

	static void restoreHidden(List<ModelPart> hidden) {
		for (ModelPart part : hidden) {
			part.visible = true;
		}
	}

	private static final Set<EntityType<?>> FLAT_CUBE_TRIM = Set.of();

	static boolean hasCubeTrim(EntityType<?> type) {
		return FLAT_CUBE_TRIM.contains(type);
	}

	static boolean trimFlatCube(EntityType<?> type, ModelPart.Cube cube) {
		if (!FLAT_CUBE_TRIM.contains(type)) {
			return false;
		}
		return cube.minX == cube.maxX || cube.minY == cube.maxY || cube.minZ == cube.maxZ;
	}

	static boolean preferFaceCube(EntityType<?> type) {
		return false;
	}

	private static final String[] FALLBACK_HEAD_NAMES = {"cube", "inside_cube", "center_head"};

	static Resolution resolve(LivingEntity entity, MobHeadKey key) {
		EntityType<?> type = entity.getType();
		try {
			Resolution offscreen = MobHeadRenderer.result(key);
			if (offscreen != null) {
				return offscreen;
			}
			if (MobHeadRenderer.pending(key)) {
				return Resolution.PENDING;
			}

			EntityRenderer<?, ?> renderer =
					Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity);
			Model<?> model = modelOf(type, renderer);
			if (model == null) {
				return Resolution.FAILED;
			}
			EntityRenderState state = renderStateOf(renderer, entity);
			Identifier texture = textureOf(type, renderer, state);
			if (texture == null) {
				return Resolution.FAILED;
			}

			boolean whole = WHOLE_ENTITY.contains(type) || iconRegion(type, model) == null;

			if (!MobHeadRenderer.started(key)
					&& (loadable(texture) || entity.getType() == EntityType.PLAYER)) {
				Resolution queued = MobHeadRenderer.request(type, key, renderer, model, state, whole);
				if (queued != null) {
					return queued;
				}
			}
			return Resolution.FAILED;
		} catch (RuntimeException e) {
			if (!warnedFailure) {
				warnedFailure = true;
				LOGGER.info("生物头像解析失败，退化为刷怪蛋/菱形 | {}", e.toString());
			}
			return Resolution.FAILED;
		}
	}

	private static void neutralize(EntityRenderState state) {
		state.ageInTicks = 0.0F;
		state.displayFireAnimation = false;
		state.nameTag = null;
		state.scoreText = null;
		state.outlineColor = EntityRenderState.NO_OUTLINE;
		if (state instanceof LivingEntityRenderState living) {
			neutralizeLiving(living);
		}
		if (state instanceof EnderDragonRenderState dragon) {
			dragon.flapTime = 0.0F;
			dragon.deathTime = 0.0F;
			dragon.hasRedOverlay = false;
		}
	}

	private static void neutralizeLiving(LivingEntityRenderState state) {
		state.bodyRot = 0.0F;
		state.yRot = 0.0F;
		state.xRot = 0.0F;
		state.walkAnimationPos = 0.0F;
		state.walkAnimationSpeed = 0.0F;
		state.ticksSinceKineticHitFeedback = 0.0F;
		state.scale = 1.0F;
		state.ageScale = 1.0F;
		state.isUpsideDown = false;
		state.isFullyFrozen = false;
		state.isAutoSpinAttack = false;
		state.hasRedOverlay = false;
		state.deathTime = 0.0F;
		state.isInWater = false;
		state.pose = Pose.STANDING;
		state.bedOrientation = null;
		state.wornHeadAnimationPos = 0.0F;
	}

	@SuppressWarnings({"rawtypes", "unchecked"})
	private static EntityRenderState renderStateOf(EntityRenderer<?, ?> renderer, LivingEntity entity) {
		EntityRenderState state = ((EntityRenderer) renderer).createRenderState(entity, 0.0F);
		neutralize(state);
		return state;
	}

	static ModelPart headPartOf(Model<?> model) {
		ModelPart root = model.root();
		if (model instanceof HeadedModel headed) {
			ModelPart head = headed.getHead();
			if (head != null && !head.isEmpty()) {
				return head;
			}
		}
		ModelPart head = child(root, PartNames.HEAD);
		if (head != null) {
			return head;
		}
		ModelPart headParts = child(root, PartNames.HEAD + "_parts");
		if (headParts != null) {
			return headParts;
		}
		ModelPart body = child(root, PartNames.BODY);
		if (body != null) {
			ModelPart bodyHead = child(body, PartNames.HEAD);
			if (bodyHead != null) {
				return bodyHead;
			}
			ModelPart bodyHeadParts = child(body, PartNames.HEAD + "_parts");
			if (bodyHeadParts != null) {
				return bodyHeadParts;
			}
		}
		for (String name : FALLBACK_HEAD_NAMES) {
			ModelPart fallback = child(root, name);
			if (fallback != null && !fallback.isEmpty()) {
				return fallback;
			}
		}
		return null;
	}

	private static ModelPart child(ModelPart parent, String name) {
		if (parent == null) {
			return null;
		}
		if (parent.hasChild(name)) {
			return parent.getChild(name);
		}
		try {
			return parent.createPartLookup().apply(name);
		} catch (RuntimeException e) {
			return null;
		}
	}

	static void pump() {
		MobHeadRenderer.pump();
	}

	private static boolean loadable(Identifier texture) {
		return Minecraft.getInstance().getResourceManager().getResource(texture).isPresent();
	}

	private static final Map<EntityType<?>, String[]> REGION_PART_OVERRIDES = Map.of(
			EntityType.SQUID, new String[]{"body"},
			EntityType.GLOW_SQUID, new String[]{"body"},
			EntityType.CHICKEN, new String[]{"head", "body"},
			EntityType.BEE, new String[]{"head", "body"},
			EntityType.GHAST, new String[]{"body"},
			EntityType.HAPPY_GHAST, new String[]{"body"},
			EntityType.STRIDER, new String[]{"body"});

	static ModelPart iconRegion(EntityType<?> type, Model<?> model) {
		String[] override = REGION_PART_OVERRIDES.get(type);
		if (override != null) {
			for (String name : override) {
				ModelPart part = child(model.root(), name);
				if (part != null) {
					return part;
				}
			}
		}
		ModelPart head = headPartOf(model);
		if (head == null) {
			return null;
		}
		return headGroup(model.root(), head);
	}

	private static ModelPart headGroup(ModelPart root, ModelPart head) {
		String[] holder = new String[1];
		root.visit(new PoseStack(), (pose, name, index, cube) -> {
			if (holder[0] != null) {
				return;
			}
			int slash = name.lastIndexOf('/');
			String leaf = slash < 0 ? name : name.substring(slash + 1);
			if (leaf.equals("head")) {
				holder[0] = name;
			}
		});
		String path = holder[0];
		if (path == null) {
			return head;
		}
		int slash = path.lastIndexOf('/');
		if (slash <= 0) {
			return head;
		}
		int prev = path.lastIndexOf('/', slash - 1);
		String parent = path.substring(prev + 1, slash);
		if (!parent.contains("head")) {
			return head;
		}
		ModelPart group = root.createPartLookup().apply(parent);
		return group != null ? group : head;
	}

	private static Model<?> modelOf(EntityType<?> type, EntityRenderer<?, ?> renderer) {
		if (renderer instanceof LivingEntityRenderer<?, ?, ?> living) {
			return living.getModel();
		}
		if (type == EntityType.ENDER_DRAGON) {
			return new EnderDragonModel(
					Minecraft.getInstance().getEntityModels().bakeLayer(ModelLayers.ENDER_DRAGON));
		}
		return null;
	}

	@SuppressWarnings({"rawtypes", "unchecked"})
	private static Identifier textureOf(EntityType<?> type, EntityRenderer<?, ?> renderer, EntityRenderState state) {
		if (renderer instanceof LivingEntityRenderer && state instanceof LivingEntityRenderState living) {
			return ((LivingEntityRenderer) renderer).getTextureLocation(living);
		}
		if (type == EntityType.ENDER_DRAGON) {
			return ENDER_DRAGON_TEXTURE;
		}
		return null;
	}

	private static final Identifier ENDER_DRAGON_TEXTURE =
			Identifier.withDefaultNamespace("textures/entity/enderdragon/dragon.png");

	static Head adopt(EntityType<?> type, MobHeadKey key, NativeImage image) {
		clearWeakPixels(image);
		dropDetachedSlivers(image);
		pruneLeaves(image);
		hardenWeakAlpha(image);
		if (DUMP_ENABLED) {
			dump(type, key, image);
		}
		outline(image);
		if (!hasContent(image)) {
			image.close();
			return null;
		}
		return register(type, key, image);
	}

	private static void clearWeakPixels(NativeImage icon) {
		int width = icon.getWidth();
		int height = icon.getHeight();
		boolean[] solid = new boolean[width * height];
		int solidCount = 0;
		int[] pixels = new int[width * height];
		for (int y = 0; y < height; y++) {
			for (int x = 0; x < width; x++) {
				int index = y * width + x;
				pixels[index] = icon.getPixel(x, y);
				if ((pixels[index] >>> 24) >= WEAK_ALPHA) {
					solid[index] = true;
					solidCount++;
				}
			}
		}
		if (solidCount * 8 < width * height) {
			return;
		}
		for (int y = 0; y < height; y++) {
			for (int x = 0; x < width; x++) {
				int index = y * width + x;
				int alpha = pixels[index] >>> 24;
				if (alpha == 0 || alpha >= WEAK_ALPHA) {
					continue;
				}
				if (!touchesSolid(solid, width, height, x, y)) {
					icon.setPixel(x, y, 0);
				}
			}
		}
	}

	private static boolean touchesSolid(boolean[] solid, int width, int height, int x, int y) {
		for (int dy = -1; dy <= 1; dy++) {
			for (int dx = -1; dx <= 1; dx++) {
				int nx = x + dx;
				int ny = y + dy;
				if ((dx != 0 || dy != 0) && nx >= 0 && ny >= 0 && nx < width && ny < height
						&& solid[ny * width + nx]) {
					return true;
				}
			}
		}
		return false;
	}

	private static final int WEAK_ALPHA = 200;

	private static void pruneLeaves(NativeImage icon) {
		int width = icon.getWidth();
		int height = icon.getHeight();
		if (!hasEnoughSolid(icon)) {
			return;
		}
		for (int y = 0; y < height; y++) {
			for (int x = 0; x < width; x++) {
				if ((icon.getPixel(x, y) >>> 24) < OUTLINE_ALPHA_NOISE) {
					continue;
				}
				if (solidNeighbors(icon, x, y) <= 1) {
					icon.setPixel(x, y, 0);
				}
			}
		}
	}

	private static int solidNeighbors(NativeImage icon, int x, int y) {
		int count = 0;
		int width = icon.getWidth();
		int height = icon.getHeight();
		for (int dy = -1; dy <= 1; dy++) {
			for (int dx = -1; dx <= 1; dx++) {
				int nx = x + dx;
				int ny = y + dy;
				if ((dx != 0 || dy != 0) && nx >= 0 && ny >= 0 && nx < width && ny < height
						&& (icon.getPixel(nx, ny) >>> 24) >= OUTLINE_ALPHA_NOISE) {
					count++;
				}
			}
		}
		return count;
	}

	private static final int OUTLINE_ALPHA_NOISE = 150;

	private static boolean hasEnoughSolid(NativeImage icon) {
		int width = icon.getWidth();
		int height = icon.getHeight();
		int solidCount = 0;
		for (int y = 0; y < height; y++) {
			for (int x = 0; x < width; x++) {
				if ((icon.getPixel(x, y) >>> 24) >= WEAK_ALPHA) {
					solidCount++;
				}
			}
		}
		return solidCount * 8 >= width * height;
	}

	private static void hardenWeakAlpha(NativeImage icon) {
		int width = icon.getWidth();
		int height = icon.getHeight();
		int solidCount = 0;
		for (int y = 0; y < height; y++) {
			for (int x = 0; x < width; x++) {
				if ((icon.getPixel(x, y) >>> 24) >= WEAK_ALPHA) {
					solidCount++;
				}
			}
		}
		if (solidCount * 8 < width * height) {
			return;
		}
		for (int y = 0; y < height; y++) {
			for (int x = 0; x < width; x++) {
				int alpha = icon.getPixel(x, y) >>> 24;
				if (alpha != 0 && alpha < WEAK_ALPHA) {
					icon.setPixel(x, y, 0);
				}
			}
		}
	}

	private static void dropDetachedSlivers(NativeImage icon) {
		int width = icon.getWidth();
		int height = icon.getHeight();
		int[] source = new int[width * height];
		for (int y = 0; y < height; y++) {
			for (int x = 0; x < width; x++) {
				source[y * width + x] = icon.getPixel(x, y);
			}
		}
		int[] label = new int[source.length];
		int[] stack = new int[source.length];
		int[] sizes = new int[source.length + 1];
		int[] minXs = new int[source.length + 1];
		int[] maxXs = new int[source.length + 1];
		int[] minYs = new int[source.length + 1];
		int[] maxYs = new int[source.length + 1];
		int bestLabel = 0;
		int bestSize = 0;
		int nextLabel = 1;
		for (int start = 0; start < source.length; start++) {
			if (label[start] != 0 || (source[start] >>> 24) < OUTLINE_ALPHA) {
				continue;
			}
			int size = 0;
			int top = 0;
			minXs[nextLabel] = width;
			maxXs[nextLabel] = -1;
			minYs[nextLabel] = height;
			maxYs[nextLabel] = -1;
			stack[top++] = start;
			label[start] = nextLabel;
			while (top > 0) {
				int current = stack[--top];
				size++;
				int x = current % width;
				int y = current / width;
				if (x < minXs[nextLabel]) {
					minXs[nextLabel] = x;
				}
				if (x > maxXs[nextLabel]) {
					maxXs[nextLabel] = x;
				}
				if (y < minYs[nextLabel]) {
					minYs[nextLabel] = y;
				}
				if (y > maxYs[nextLabel]) {
					maxYs[nextLabel] = y;
				}
				if (x > 0) {
					top = push(label, stack, top, source, current - 1, nextLabel);
				}
				if (x < width - 1) {
					top = push(label, stack, top, source, current + 1, nextLabel);
				}
				if (y > 0) {
					top = push(label, stack, top, source, current - width, nextLabel);
				}
				if (y < height - 1) {
					top = push(label, stack, top, source, current + width, nextLabel);
				}
			}
			sizes[nextLabel] = size;
			if (size > bestSize) {
				bestSize = size;
				bestLabel = nextLabel;
			}
			nextLabel++;
		}
		if (bestLabel == 0) {
			return;
		}
		boolean[] nearMain = new boolean[source.length];
		for (int y = 0; y < height; y++) {
			for (int x = 0; x < width; x++) {
				if (label[y * width + x] != bestLabel) {
					continue;
				}
				for (int dy = -SILVER_MAX_GAP; dy <= SILVER_MAX_GAP; dy++) {
					for (int dx = -SILVER_MAX_GAP; dx <= SILVER_MAX_GAP; dx++) {
						int nx = x + dx;
						int ny = y + dy;
						if (nx >= 0 && ny >= 0 && nx < width && ny < height) {
							nearMain[ny * width + nx] = true;
						}
					}
				}
			}
		}
		boolean[] drop = new boolean[nextLabel];
		for (int i = 0; i < source.length; i++) {
			int value = label[i];
			if (value != 0 && value != bestLabel && !nearMain[i]) {
				drop[value] = true;
			}
		}
		for (int i = 0; i < source.length; i++) {
			int value = label[i];
			boolean sliver = value != 0 && value != bestLabel
					&& (sizes[value] < MIN_SLIVER_PIXELS
							|| maxXs[value] - minXs[value] < 1
							|| maxYs[value] - minYs[value] < 1);
			if (drop[value] || sliver) {
				icon.setPixel(i % width, i / width, 0);
			}
		}
	}

	private static final int MIN_SLIVER_PIXELS = 3;

	private static final int SILVER_MAX_GAP = 3;

	private static int push(int[] label, int[] stack, int top, int[] source, int index, int value) {
		if (label[index] != 0 || (source[index] >>> 24) < OUTLINE_ALPHA) {
			return top;
		}
		label[index] = value;
		stack[top] = index;
		return top + 1;
	}

	private static final int OUTLINE_COLOR = 0xFF101014;

	private static final int OUTLINE_ALPHA = 150;

	private static void outline(NativeImage icon) {
		int width = icon.getWidth();
		int height = icon.getHeight();
		int[] source = new int[width * height];
		for (int py = 0; py < height; py++) {
			for (int px = 0; px < width; px++) {
				source[py * width + px] = icon.getPixel(px, py);
			}
		}
		for (int py = 0; py < height; py++) {
			for (int px = 0; px < width; px++) {
				if ((source[py * width + px] >>> 24) >= OUTLINE_ALPHA) {
					continue;
				}
				boolean nearContent = false;
				for (int dy = -1; dy <= 1 && !nearContent; dy++) {
					for (int dx = -1; dx <= 1; dx++) {
						if (dx == 0 && dy == 0) {
							continue;
						}
						int nx = px + dx;
						int ny = py + dy;
						if (nx < 0 || ny < 0 || nx >= width || ny >= height) {
							continue;
						}
						if ((source[ny * width + nx] >>> 24) >= OUTLINE_ALPHA) {
							nearContent = true;
							break;
						}
					}
				}
				if (nearContent) {
					icon.setPixel(px, py, OUTLINE_COLOR);
				}
			}
		}
	}

	private static boolean hasContent(NativeImage icon) {
		for (int py = 0; py < icon.getHeight(); py++) {
			for (int px = 0; px < icon.getWidth(); px++) {
				if ((icon.getPixel(px, py) >>> 24) != 0) {
					return true;
				}
			}
		}
		return false;
	}

	private static Head register(EntityType<?> type, MobHeadKey key, NativeImage icon) {
		Identifier id = iconId(type, key);
		Minecraft.getInstance().getTextureManager().register(id, new HeadTexture(id.toString(), icon));
		return new Head(id, icon.getWidth(), icon.getHeight());
	}

	private static void dump(EntityType<?> type, MobHeadKey key, NativeImage icon) {
		try {
			Path directory = Path.of(DUMP_DIRECTORY);
			Files.createDirectories(directory);
			Path file = directory.resolve(dumpFileName(type, key));
			icon.writeToFile(file);
		} catch (RuntimeException | IOException e) {
			if (!warnedDump) {
				warnedDump = true;
				LOGGER.info("生物头像导出失败（调试开关），忽略 | {}", e.toString());
			}
		}
	}

	private static String dumpFileName(EntityType<?> type, MobHeadKey key) {
		String path = iconId(type, key).getPath();
		int slash = path.lastIndexOf('/');
		return (slash < 0 ? path : path.substring(slash + 1)) + ".png";
	}

	private static Identifier iconId(EntityType<?> type, MobHeadKey key) {
		Identifier typeKey = EntityType.getKey(type);
		String raw = typeKey == null ? "unknown" : typeKey.toString();
		StringBuilder path = new StringBuilder("dynamic/mob_head/");
		for (int i = 0; i < raw.length(); i++) {
			char c = raw.charAt(i);
			boolean ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
					|| c == '_' || c == '.' || c == '-' || c == '/';
			path.append(ok ? c : '_');
		}
		path.append('_').append(Integer.toHexString(key.hashCode()));
		return Identifier.fromNamespaceAndPath(SinanConstants.MOD_ID, path.toString());
	}

	private static final class HeadTexture extends DynamicTexture {

		private HeadTexture(String label, NativeImage pixels) {
			super(() -> label, pixels);
			this.sampler = RenderSystem.getSamplerCache().getSampler(AddressMode.CLAMP_TO_EDGE,
					AddressMode.CLAMP_TO_EDGE, FilterMode.NEAREST, FilterMode.NEAREST, false);
		}
	}
}
