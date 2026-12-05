package sinanmap.client.radar;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.mojang.blaze3d.ProjectionType;
import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.buffers.GpuBufferSlice;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.systems.ScissorState;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.Projection;
import net.minecraft.client.renderer.ProjectionMatrixBuffer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.MovingBlockRenderState;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.geometry.BakedQuad;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.Vec3;

import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.lwjgl.system.MemoryStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import sinanmap.common.SinanConstants;

final class MobHeadRenderer {

	private static final Logger LOGGER = LoggerFactory.getLogger(SinanConstants.MOD_ID);

	private static final int SUPERSAMPLE = 1;

	private static final int CANVAS = MobHeads.ICON_LONG_SIDE * SUPERSAMPLE;

	private static final int SIZE = MobHeads.ICON_LONG_SIDE;

	private static final Set<EntityType<?>> SIDE_VIEW_TYPES = Set.of(
			EntityType.COD, EntityType.SALMON, EntityType.PUFFERFISH, EntityType.TROPICAL_FISH,
			EntityType.NAUTILUS, EntityType.ZOMBIE_NAUTILUS);

	private static final Set<EntityType<?>> TOP_VIEW_TYPES = Set.of(EntityType.PHANTOM);

	private static final Matrix4f TOP_VIEW_ROTATION = new Matrix4f().rotationX((float) (-Math.PI / 2.0));

	private static final Matrix4f SIDE_VIEW_ROTATION = new Matrix4f().rotationY((float) (Math.PI / 2.0));

	private static final Set<EntityType<?>> KEEP_MODEL_POSE_TYPES =
			Set.of(EntityType.HOGLIN, EntityType.ZOGLIN);

	private static boolean keepModelPose(EntityType<?> type) {
		return KEEP_MODEL_POSE_TYPES.contains(type);
	}

	private static final float FILL = 0.86F;

	private static final float HEAD_FIT_MARGIN = 1.2F;

	private static final float HEAD_FRAME_EXPAND = 2.6F;

	private static final float HORSE_FRAME_EXPAND = 2.05F;

	private static final float HORSE_FRAME_EXTEND = 1.25F;

	private static final float CAMEL_FRAME_EXPAND = 1.7F;

	private static final float WHOLE_REGION_TRIM = 0.68F;

	private static final float WARDEN_FRAME_TRIM = 0.8F;

	private static final float WITCH_FRAME_TRIM = 1.0F;

	private static float frameExpand(EntityType<?> type) {
		return horseFamily(type) ? HORSE_FRAME_EXPAND : HEAD_FRAME_EXPAND;
	}

	private static boolean horseFamily(EntityType<?> type) {
		return type == EntityType.HORSE || type == EntityType.DONKEY || type == EntityType.MULE
				|| type == EntityType.SKELETON_HORSE || type == EntityType.ZOMBIE_HORSE;
	}

	private static final float LAYER_DEPTH_BIAS = 1.0E-3F;

	private static final float GUARDIAN_FRAME_MARGIN = 1.0F;

	private static final float GUARDIAN_SPIKE_SCALE = 1.8F;

	private static final int GUARDIAN_SPIKE_COUNT = 12;

	private static final String GUARDIAN_SPIKE_PREFIX = "spike";

	private static final float DEPTH_RANGE = 1000.0F;

	private static final int FULL_BRIGHT = 0xF000F0;

	private static final int VERTEX_BUFFER_BYTES = 1 << 18;

	private static final int MAX_JOBS_PER_FRAME = 1;

	private static final long FRAME_BUDGET_NANOS = 2_000_000L;

	private static final long MIN_PUMP_INTERVAL_NANOS = 4_000_000L;

	private static final long READBACK_TIMEOUT_NANOS = 2_000_000_000L;

	private enum State {
		PENDING,
		DONE,
		FAILED
	}

	private static final class Layer {

		private final Model<?> model;
		private final ModelPart part;
		private final RenderType renderType;
		private final int color;

		private Layer(Model<?> model, ModelPart part, RenderType renderType, int color) {
			this.model = model;
			this.part = part;
			this.renderType = renderType;
			this.color = color;
		}
	}

	private static final class Capture implements SubmitNodeCollector {

		private final List<Layer> layers = new ArrayList<>();

		private void reset() {
			this.layers.clear();
		}

		@Override
		public OrderedSubmitNodeCollector order(int order) {
			return this;
		}

		@Override
		public <S> void submitModel(Model<? super S> model, S state, PoseStack poseStack, RenderType renderType,
				int light, int overlay, int color, TextureAtlasSprite sprite, int outlineColor,
				ModelFeatureRenderer.CrumblingOverlay crumbling) {
			this.layers.add(new Layer(model, null, renderType, color));
		}

		@Override
		public void submitModelPart(ModelPart part, PoseStack poseStack, RenderType renderType, int light,
				int overlay, TextureAtlasSprite sprite, boolean visible, boolean skipDraw, int color,
				ModelFeatureRenderer.CrumblingOverlay crumbling, int outlineColor) {
			this.layers.add(new Layer(null, part, renderType, -1));
		}

		@Override
		public void submitShadow(PoseStack poseStack, float radius, List<EntityRenderState.ShadowPiece> pieces) {
		}

		@Override
		public void submitNameTag(PoseStack poseStack, Vec3 pos, int light, Component name, boolean discrete,
				int backgroundColor, double distanceSq, CameraRenderState camera) {
		}

		@Override
		public void submitText(PoseStack poseStack, float x, float y, FormattedCharSequence text, boolean shadow,
				Font.DisplayMode mode, int light, int color, int backgroundColor, int outlineColor) {
		}

		@Override
		public void submitFlame(PoseStack poseStack, EntityRenderState state, Quaternionf rotation) {
		}

		@Override
		public void submitLeash(PoseStack poseStack, EntityRenderState.LeashState leash) {
		}

		@Override
		public void submitMovingBlock(PoseStack poseStack, MovingBlockRenderState state) {
		}

		@Override
		public void submitBlockModel(PoseStack poseStack, RenderType renderType, List<BlockStateModelPart> parts,
				int[] tints, int light, int overlay, int color) {
		}

		@Override
		public void submitBreakingBlockModel(PoseStack poseStack, BlockStateModel model, long seed, int progress) {
		}

		@Override
		public void submitItem(PoseStack poseStack, ItemDisplayContext context, int light, int overlay, int color,
				int[] tints, List<BakedQuad> quads, ItemStackRenderState.FoilType foil) {
		}

		@Override
		public void submitCustomGeometry(PoseStack poseStack, RenderType renderType,
				SubmitNodeCollector.CustomGeometryRenderer renderer) {
		}

		@Override
		public void submitParticleGroup(SubmitNodeCollector.ParticleGroupRenderer renderer) {
		}
	}

	private static final class Job {

		private final EntityType<?> type;
		private final MobHeadKey key;
		private final EntityRenderer<?, ?> renderer;
		private final Model<?> model;
		private final EntityRenderState state;
		private final boolean wholeEntity;

		private State state$;
		private MobHeads.Resolution result;
		private long readbackIssuedNanos;
		private TextureTarget offscreen;

		private Job(EntityType<?> type, MobHeadKey key, EntityRenderer<?, ?> renderer, Model<?> model,
				EntityRenderState state, boolean wholeEntity) {
			this.type = type;
			this.key = key;
			this.renderer = renderer;
			this.model = model;
			this.state = state;
			this.wholeEntity = wholeEntity;
			this.state$ = State.PENDING;
		}
	}

	private static final Map<MobHeadKey, Job> JOBS = new HashMap<>();

	private static final List<Job> QUEUE = new ArrayList<>();
	private static int queueHead;
	private static long lastPumpNanos;

	private static boolean disabled;
	private static boolean warnedFailure;

	private static boolean ready;
	private static Projection projection;
	private static ProjectionMatrixBuffer projectionBuffer;

	private static ByteBufferBuilder vertexBuffers;
	private static MultiBufferSource.BufferSource batches;
	private static PoseStack poseStack;

	private static GpuBuffer headLights;
	private static GpuBufferSlice HEAD_LIGHTS;
	private static final Capture CAPTURE = new Capture();
	private static final PoseStack scratchStack = new PoseStack();
	private static final PoseStack measureStack = new PoseStack();
	private static final CameraRenderState camera = new CameraRenderState();

	private static final float MODEL_UNITS_PER_BLOCK = 16.0F;

	private static GpuBuffer readbackBuffer;
	private static boolean readbackBusy;

	private static long readbackBusySince;

	private static float anchorX;
	private static float anchorY;
	private static float anchorZ;
	private static float span;

	private static final Matrix4f measureMatrix = new Matrix4f();
	private static final Vector3f measurePoint = new Vector3f();
	private static String measureSelfPath;
	private static float measureHeadVolume;
	private static float measureHeadAspect = Float.MAX_VALUE;
	private static float measureHeadAnchorX;
	private static float measureHeadAnchorY;
	private static float measureHeadAnchorZ;
	private static float measureHeadSpan;
	private static float measureSelfVolume;
	private static float measureSelfAspect = Float.MAX_VALUE;
	private static final float SELF_VOLUME_FLOOR = 0.1F;

	private static final float MIN_SANE_FACE_SPAN = 0.3F;
	private static float measureSelfMaxVolume;
	private static float measureSelfAnchorX;
	private static float measureSelfAnchorY;
	private static float measureSelfAnchorZ;
	private static float measureSelfSpan;

	private static boolean boxValid;
	private static float boxMinX;
	private static float boxMaxX;
	private static float boxMinY;
	private static float boxMaxY;
	private static float boxMinZ;
	private static float boxMaxZ;

	private MobHeadRenderer() {
	}

	static MobHeads.Resolution result(MobHeadKey key) {
		Job job = JOBS.get(key);
		return job != null && job.state$ == State.DONE ? job.result : null;
	}

	static boolean pending(MobHeadKey key) {
		Job job = JOBS.get(key);
		if (job == null || job.state$ != State.PENDING) {
			return false;
		}
		if (job.readbackIssuedNanos != 0L
				&& System.nanoTime() - job.readbackIssuedNanos > READBACK_TIMEOUT_NANOS) {
			job.state$ = State.FAILED;
			destroyOffscreen(job);
			return false;
		}
		return true;
	}

	static boolean started(MobHeadKey key) {
		return JOBS.containsKey(key);
	}

	static MobHeads.Resolution request(EntityType<?> type, MobHeadKey key, EntityRenderer<?, ?> renderer,
			Model<?> model, EntityRenderState state, boolean wholeEntity) {
		if (disabled || !RenderSystem.isOnRenderThread()) {
			return null;
		}
		try {
			ensureResources();
			Job job = new Job(type, key.copy(), renderer, model, state, wholeEntity);
			JOBS.put(job.key, job);
			QUEUE.add(job);
			return MobHeads.Resolution.PENDING;
		} catch (RuntimeException e) {
			disable("初始化失败", e);
			return null;
		}
	}

	static void pump() {
		if (disabled || queueHead >= QUEUE.size() || !RenderSystem.isOnRenderThread()) {
			return;
		}
		if (readbackBusy && System.nanoTime() - readbackBusySince > READBACK_TIMEOUT_NANOS) {
			readbackBusy = false;
			readbackBuffer = null;
		}
		long now = System.nanoTime();
		if (now - lastPumpNanos < MIN_PUMP_INTERVAL_NANOS) {
			return;
		}
		lastPumpNanos = now;
		int drawn = 0;
		while (drawn < MAX_JOBS_PER_FRAME && queueHead < QUEUE.size()) {
			render(QUEUE.get(queueHead++));
			drawn++;
			if (System.nanoTime() - now >= FRAME_BUDGET_NANOS) {
				break;
			}
		}
		if (queueHead >= QUEUE.size()) {
			QUEUE.clear();
			queueHead = 0;
		}
	}

	private static void render(Job job) {
		try {
			job.offscreen = new TextureTarget("sinanmap mob head", CANVAS, CANVAS, true);
			draw(job);
		} catch (RuntimeException e) {
			job.state$ = State.FAILED;
			if (!warnedFailure) {
				warnedFailure = true;
				LOGGER.info("离屏头像渲染失败，退化为刷怪蛋/色点 | {}", e.toString());
			}
		} finally {
			job.model.resetPose();
			if (job.state$ != State.PENDING) {
				destroyOffscreen(job);
			}
		}
	}

	private static void destroyOffscreen(Job job) {
		if (job.offscreen != null) {
			job.offscreen.destroyBuffers();
			job.offscreen = null;
		}
	}

	@SuppressWarnings({"rawtypes", "unchecked"})
	private static void draw(Job job) {
		Model<?> model = job.model;

		TextureTarget target = job.offscreen;

		model.resetPose();
		((Model) model).setupAnim(job.state);

		CAPTURE.reset();
		scratchStack.pushPose();
		try {
			((EntityRenderer) job.renderer).submit(job.state, scratchStack, CAPTURE, camera);
		} finally {
			scratchStack.popPose();
		}

		Layer main = null;
		for (Layer layer : CAPTURE.layers) {
			if (layer.model != null) {
				main = layer;
				break;
			}
		}
		if (main == null || CAPTURE.layers.isEmpty()) {
			job.state$ = State.FAILED;
			return;
		}
		ModelPart region = job.wholeEntity ? main.model.root() : MobHeads.iconRegion(job.type, main.model);
		if (region == null) {
			job.state$ = State.FAILED;
			return;
		}
		if (job.type == EntityType.GUARDIAN || job.type == EntityType.ELDER_GUARDIAN) {
			stretchGuardianSpikes(model);
		}

		Matrix4f wholeBase = null;
		if (job.wholeEntity && SIDE_VIEW_TYPES.contains(job.type)) {
			wholeBase = SIDE_VIEW_ROTATION;
		} else if (job.wholeEntity && TOP_VIEW_TYPES.contains(job.type)) {
			wholeBase = TOP_VIEW_ROTATION;
		}
		boolean keepPose = job.wholeEntity || keepModelPose(job.type);
		Matrix4f base = keepPose ? wholeBase : inverseOf(region);
		boolean frameOnHead = job.wholeEntity && MobHeads.frameOnHead(job.type);
		boolean measured;
		boolean preferFaceCube = MobHeads.preferFaceCube(job.type);
		if (frameOnHead) {
			measured = measureIconBox(region, base == null ? new Matrix4f() : base, preferFaceCube);
			if (measured) {
				span *= frameExpand(job.type);
				boolean extendTarget = horseFamily(job.type);
				if (extendTarget) {
					float grown = span * HORSE_FRAME_EXTEND;
					anchorY += (grown - span) * 0.5F;
					span = grown;
				}
			} else {
				measured = measureSubtree(region, base);
			}
		} else if (job.wholeEntity || MobHeads.frameWholeRegion(job.type)) {
			measured = measureSubtree(region, base);
			if (measured && MobHeads.trimNeck(job.type)) {
				span *= WHOLE_REGION_TRIM;
				anchorY = boxMinY + span * 0.36F;
			}
			if (measured && (job.type == EntityType.WARDEN || job.type == EntityType.WITCH)) {
				span *= job.type == EntityType.WARDEN ? WARDEN_FRAME_TRIM : WITCH_FRAME_TRIM;
				anchorY = job.type == EntityType.WARDEN
						? boxMinY + span * 0.5F
						: boxMaxY - span * 0.5F;
			}
		} else {
			measured = measureIconBox(region, base, preferFaceCube);
		}
		if (measured && (job.type == EntityType.GUARDIAN || job.type == EntityType.ELDER_GUARDIAN)) {
			span *= GUARDIAN_FRAME_MARGIN;
		}
		if (!measured) {
			job.state$ = State.FAILED;
			return;
		}
		if (!(span > 1.0E-4F)) {
			job.state$ = State.FAILED;
			return;
		}
		float scale = FILL * CANVAS / span;

		Set<ModelPart> headParts = null;
		if (!job.wholeEntity) {
			headParts = new HashSet<>();
			for (Layer layer : CAPTURE.layers) {
				if (layer.model == null) {
					continue;
				}
				ModelPart part = MobHeads.iconRegion(job.type, layer.model);
				if (part != null) {
					headParts.addAll(part.getAllParts());
				}
			}
		}

		GpuTextureView oldColor = RenderSystem.outputColorTextureOverride;
		GpuTextureView oldDepth = RenderSystem.outputDepthTextureOverride;
		GpuBufferSlice oldProjection = RenderSystem.getProjectionMatrixBuffer();
		ProjectionType oldProjectionType = RenderSystem.getProjectionType();
		GpuBufferSlice oldLights = RenderSystem.getShaderLights();
		ScissorState scissor = RenderSystem.getScissorStateForRenderTypeDraws();
		boolean scissorWasOn = scissor.enabled();
		int scissorX = scissor.x();
		int scissorY = scissor.y();
		int scissorWidth = scissor.width();
		int scissorHeight = scissor.height();
		Matrix4fStack modelView = RenderSystem.getModelViewStack();
		boolean modelViewPushed = false;
		GpuBuffer readback = null;
		boolean readbackIssued = false;
		try {
			CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
			RenderSystem.outputColorTextureOverride = target.getColorTextureView();
			RenderSystem.outputDepthTextureOverride = target.getDepthTextureView();
			encoder.clearColorAndDepthTextures(target.getColorTexture(), 0, target.getDepthTexture(), 1.0);
			projection.setupOrtho(DEPTH_RANGE, -DEPTH_RANGE, CANVAS, CANVAS, false);
			RenderSystem.setProjectionMatrix(projectionBuffer.getBuffer(projection), ProjectionType.ORTHOGRAPHIC);
			RenderSystem.disableScissorForRenderTypeDraws();
			RenderSystem.setShaderLights(HEAD_LIGHTS);

			modelView.pushMatrix();
			modelViewPushed = true;
			modelView.identity();
			try {
				for (Layer layer : CAPTURE.layers) {
					ModelPart part;
					Matrix4f layerBase;
					if (layer.model != null) {
						part = job.wholeEntity ? layer.model.root() : MobHeads.iconRegion(job.type, layer.model);
						layerBase = keepPose ? wholeBase : (part == null ? null : inverseOf(part));
					} else {
						if (headParts == null || !headParts.contains(layer.part)) {
							continue;
						}
						part = layer.part;
						layerBase = base;
					}
					if (part == null || layer.renderType.isOutline()) {
						continue;
					}
					poseStack.pushPose();
					try {
						poseStack.translate(CANVAS / 2.0F, CANVAS / 2.0F, layer == main ? 0.0F : -LAYER_DEPTH_BIAS);
						poseStack.scale(scale, -scale, scale);
						poseStack.translate(-anchorX, -anchorY, -anchorZ);
						if (layerBase != null) {
							poseStack.mulPose(layerBase);
						}
						List<ModelPart> hidden = MobHeads.hideExcluded(job.type, part);
						try {
							renderLayer(job.type, part, poseStack, layer);
							batches.endBatch();
						} finally {
							MobHeads.restoreHidden(hidden);
						}
					} finally {
						poseStack.popPose();
					}
				}
			} finally {
				batches.endBatch();
			}
			modelView.popMatrix();
			modelViewPushed = false;

			GpuBuffer issued = acquireReadbackBuffer();
			readback = issued;
			encoder.copyTextureToBuffer(target.getColorTexture(), issued, 0L,
					() -> complete(job, issued, encoder), 0);
			readbackIssued = true;
			job.readbackIssuedNanos = System.nanoTime();
		} finally {
			if (modelViewPushed) {
				modelView.popMatrix();
			}
			RenderSystem.outputColorTextureOverride = oldColor;
			RenderSystem.outputDepthTextureOverride = oldDepth;
			RenderSystem.setProjectionMatrix(oldProjection, oldProjectionType);
			RenderSystem.setShaderLights(oldLights);
			if (scissorWasOn) {
				RenderSystem.enableScissorForRenderTypeDraws(scissorX, scissorY, scissorWidth, scissorHeight);
			} else {
				RenderSystem.disableScissorForRenderTypeDraws();
			}
			if (!readbackIssued && readback != null) {
				releaseReadbackBuffer(readback);
			}
		}
	}

	private static void renderLayer(EntityType<?> type, ModelPart part, PoseStack poseStack, Layer layer) {
		VertexConsumer buffer = batches.getBuffer(layer.renderType);
		if (!MobHeads.hasCubeTrim(type)) {
			part.render(poseStack, buffer, FULL_BRIGHT, OverlayTexture.NO_OVERLAY, layer.color);
			return;
		}
		part.visit(poseStack, (pose, name, index, cube) -> {
			if (MobHeads.trimFlatCube(type, cube)) {
				return;
			}
			cube.compile(pose, buffer, FULL_BRIGHT, OverlayTexture.NO_OVERLAY, layer.color);
		});
	}

	private static void complete(Job job, GpuBuffer buffer, CommandEncoder encoder) {
		try (GpuBuffer.MappedView view = encoder.mapBuffer(buffer, true, false)) {
			ByteBuffer pixels = view.data();
			NativeImage canvas = new NativeImage(CANVAS, CANVAS, false);
			for (int y = 0; y < CANVAS; y++) {
				int sourceY = CANVAS - 1 - y;
				for (int x = 0; x < CANVAS; x++) {
					int index = (sourceY * CANVAS + x) * 4;
					int red = pixels.get(index) & 0xFF;
					int green = pixels.get(index + 1) & 0xFF;
					int blue = pixels.get(index + 2) & 0xFF;
					int alpha = pixels.get(index + 3) & 0xFF;
					canvas.setPixel(x, y, alpha << 24 | red << 16 | green << 8 | blue);
				}
			}
			NativeImage icon = downsample(canvas);
			canvas.close();
			MobHeads.Head head = MobHeads.adopt(job.type, job.key, icon);
			if (head == null) {
				job.state$ = State.FAILED;
			} else {
				job.result = new MobHeads.Resolution(head, false);
				job.state$ = State.DONE;
			}
		} catch (RuntimeException e) {
			job.state$ = State.FAILED;
			if (!warnedFailure) {
				warnedFailure = true;
				LOGGER.info("离屏头像回读失败，退化为刷怪蛋/色点 | {}", e.toString());
			}
		} finally {
			releaseReadbackBuffer(buffer);
			destroyOffscreen(job);
		}
	}

	private static NativeImage downsample(NativeImage source) {
		NativeImage icon = new NativeImage(SIZE, SIZE, false);
		int samples = SUPERSAMPLE * SUPERSAMPLE;
		for (int y = 0; y < SIZE; y++) {
			for (int x = 0; x < SIZE; x++) {
				long red = 0L;
				long green = 0L;
				long blue = 0L;
				long alpha = 0L;
				for (int sy = 0; sy < SUPERSAMPLE; sy++) {
					for (int sx = 0; sx < SUPERSAMPLE; sx++) {
						int argb = source.getPixel(x * SUPERSAMPLE + sx, y * SUPERSAMPLE + sy);
						int a = argb >>> 24;
						red += (long) ((argb >>> 16) & 0xFF) * a;
						green += (long) ((argb >>> 8) & 0xFF) * a;
						blue += (long) (argb & 0xFF) * a;
						alpha += a;
					}
				}
				if (alpha == 0L) {
					continue;
				}
				int outAlpha = (int) (alpha / samples);
				icon.setPixel(x, y, outAlpha << 24
						| (int) (red / alpha) << 16
						| (int) (green / alpha) << 8
						| (int) (blue / alpha));
			}
		}
		return icon;
	}

	private static boolean measureIconBox(ModelPart region, Matrix4f base, boolean preferFaceCube) {
		measureSelfPath = null;
		measureHeadVolume = -1.0F;
		measureHeadAspect = Float.MAX_VALUE;
		measureSelfVolume = -1.0F;
		measureSelfAspect = Float.MAX_VALUE;
		measureSelfMaxVolume = 0.0F;
		region.visit(measureStack, (pose, name, index, cube) -> {
			if (measureSelfPath == null) {
				measureSelfPath = name;
			}
			if (measureSelfPath.equals(name)) {
				float volume = (cube.maxX - cube.minX) * (cube.maxY - cube.minY) * (cube.maxZ - cube.minZ);
				measureSelfMaxVolume = Math.max(measureSelfMaxVolume, volume);
			}
		});
		region.visit(measureStack, (pose, name, index, cube) -> {
			if (measureSelfPath == null) {
				measureSelfPath = name;
			}
			boolean head = isHeadLeaf(name);
			if (!head && !measureSelfPath.equals(name)) {
				return;
			}
			float volume = (cube.maxX - cube.minX) * (cube.maxY - cube.minY) * (cube.maxZ - cube.minZ);
			if (head) {
				float aspect = cubeAspect(cube);
				if (aspect < measureHeadAspect
						|| (aspect == measureHeadAspect && volume > measureHeadVolume)) {
					measureHeadAspect = aspect;
					measureHeadVolume = volume;
					storeAnchor(base, pose, cube, true);
				}
			} else if (preferFaceCube
					? (cubeAspect(cube) < measureSelfAspect
							|| (cubeAspect(cube) == measureSelfAspect && volume > measureSelfVolume))
					: (volume > measureSelfVolume && volume >= measureSelfMaxVolume * SELF_VOLUME_FLOOR)) {
				measureSelfAspect = cubeAspect(cube);
				measureSelfVolume = volume;
				storeAnchor(base, pose, cube, false);
			}
		});
		if (measureHeadVolume >= 0.0F) {
			anchorX = measureHeadAnchorX;
			anchorY = measureHeadAnchorY;
			anchorZ = measureHeadAnchorZ;
			span = fitSpan(measureHeadSpan);
			return span >= MIN_SANE_FACE_SPAN || measureSubtree(region, base);
		}
		if (measureSelfVolume >= 0.0F) {
			anchorX = measureSelfAnchorX;
			anchorY = measureSelfAnchorY;
			anchorZ = measureSelfAnchorZ;
			span = fitSpan(measureSelfSpan);
			if (span >= MIN_SANE_FACE_SPAN) {
				return true;
			}
			if (!measureSubtree(region, base)) {
				return false;
			}
			span *= MIN_SANE_SUBTREE_MARGIN;
			return true;
		}
		return false;
	}

	private static final float MIN_SANE_SUBTREE_MARGIN = 1.15F;

	private static float cubeAspect(ModelPart.Cube cube) {
		float x = cube.maxX - cube.minX;
		float y = cube.maxY - cube.minY;
		float z = cube.maxZ - cube.minZ;
		float max = Math.max(x, Math.max(y, z));
		float min = Math.min(x, Math.min(y, z));
		return min <= 0.0F ? Float.MAX_VALUE : max / min;
	}

	private static float fitSpan(float faceSpan) {
		return faceSpan * HEAD_FIT_MARGIN;
	}


	private static void storeAnchor(Matrix4f base, PoseStack.Pose pose, ModelPart.Cube cube, boolean head) {
		measureMatrix.set(base).mul(pose.pose());
		measurePoint.set(0.0F, (cube.minY + cube.maxY) * 0.5F / MODEL_UNITS_PER_BLOCK,
				(cube.minZ + cube.maxZ) * 0.5F / MODEL_UNITS_PER_BLOCK);
		measureMatrix.transformPosition(measurePoint);
		float boxSpan = Math.max(cube.maxX - cube.minX, cube.maxY - cube.minY) / MODEL_UNITS_PER_BLOCK;
		if (head) {
			measureHeadAnchorX = measurePoint.x;
			measureHeadAnchorY = measurePoint.y;
			measureHeadAnchorZ = measurePoint.z;
			measureHeadSpan = boxSpan;
		} else {
			measureSelfAnchorX = measurePoint.x;
			measureSelfAnchorY = measurePoint.y;
			measureSelfAnchorZ = measurePoint.z;
			measureSelfSpan = boxSpan;
		}
	}

	private static boolean isHeadLeaf(String name) {
		int slash = name.lastIndexOf('/');
		String leaf = slash < 0 ? name : name.substring(slash + 1);
		return leaf.equals("head");
	}

	private static boolean measureSubtree(ModelPart part, Matrix4f base) {
		if (!measureSubtreeBounds(part, base)) {
			return false;
		}
		span = Math.max(boxMaxX - boxMinX, boxMaxY - boxMinY);
		anchorX = (boxMinX + boxMaxX) * 0.5F;
		anchorY = (boxMinY + boxMaxY) * 0.5F;
		anchorZ = (boxMinZ + boxMaxZ) * 0.5F;
		return true;
	}

	private static boolean measureSubtreeBounds(ModelPart part, Matrix4f base) {
		boxValid = false;
		measureStack.pushPose();
		try {
			if (base != null) {
				measureStack.mulPose(base);
			}
			part.getExtentsForGui(measureStack, MobHeadRenderer::accumulateBox);
		} finally {
			measureStack.popPose();
		}
		return boxValid;
	}

	private static void accumulateBox(Vector3fc point) {
		float x = point.x();
		float y = point.y();
		float z = point.z();
		if (!boxValid) {
			boxValid = true;
			boxMinX = boxMaxX = x;
			boxMinY = boxMaxY = y;
			boxMinZ = boxMaxZ = z;
			return;
		}
		boxMinX = Math.min(boxMinX, x);
		boxMaxX = Math.max(boxMaxX, x);
		boxMinY = Math.min(boxMinY, y);
		boxMaxY = Math.max(boxMaxY, y);
		boxMinZ = Math.min(boxMinZ, z);
		boxMaxZ = Math.max(boxMaxZ, z);
	}

	private static Matrix4f inverseOf(ModelPart part) {
		PoseStack stack = new PoseStack();
		part.translateAndRotate(stack);
		return new Matrix4f(stack.last().pose()).invert();
	}

	private static void stretchGuardianSpikes(Model<?> model) {
		ModelPart head = childPart(model.root(), "head");
		if (head == null) {
			return;
		}
		for (int i = 0; i < GUARDIAN_SPIKE_COUNT; i++) {
			ModelPart spike = childPart(head, GUARDIAN_SPIKE_PREFIX + i);
			if (spike == null) {
				continue;
			}
			spike.xScale = GUARDIAN_SPIKE_SCALE;
			spike.yScale = GUARDIAN_SPIKE_SCALE;
			spike.zScale = GUARDIAN_SPIKE_SCALE;
		}
	}

	private static ModelPart childPart(ModelPart parent, String name) {
		return parent != null && parent.hasChild(name) ? parent.getChild(name) : null;
	}

	private static void ensureResources() {
		if (ready) {
			return;
		}
		projection = new Projection();
		projectionBuffer = new ProjectionMatrixBuffer("sinanmap mob heads");
		vertexBuffers = new ByteBufferBuilder(VERTEX_BUFFER_BYTES);
		batches = MultiBufferSource.immediate(vertexBuffers);
		poseStack = new PoseStack();
		buildHeadLights();
		ready = true;
	}

	private static void buildHeadLights() {
		float[] lights = {
				0.0F, 0.0F, -1.0F, 0.0F,
				-0.19612F, -0.98058F, 0.0F, 0.0F,
		};
		ByteBuffer data = ByteBuffer.allocateDirect(lights.length * Float.BYTES).order(ByteOrder.nativeOrder());
		for (float value : lights) {
			data.putFloat(value);
		}
		data.flip();
		headLights = RenderSystem.getDevice().createBuffer(() -> "sinanmap mob head lights",
				GpuBuffer.USAGE_UNIFORM | GpuBuffer.USAGE_COPY_DST, data);
		HEAD_LIGHTS = headLights.slice();
	}

	private static GpuBuffer acquireReadbackBuffer() {
		if (readbackBuffer == null) {
			readbackBuffer = createReadbackBuffer();
		}
		if (!readbackBusy) {
			readbackBusy = true;
			readbackBusySince = System.nanoTime();
			return readbackBuffer;
		}
		return createReadbackBuffer();
	}

	private static GpuBuffer createReadbackBuffer() {
		return RenderSystem.getDevice().createBuffer(
				() -> "sinanmap mob head readback",
				GpuBuffer.USAGE_MAP_READ | GpuBuffer.USAGE_COPY_DST,
				(long) CANVAS * CANVAS * 4);
	}

	private static void releaseReadbackBuffer(GpuBuffer buffer) {
		if (buffer == readbackBuffer) {
			readbackBusy = false;
		} else {
			buffer.close();
		}
	}

	private static void disable(String what, RuntimeException e) {
		disabled = true;
		if (!warnedFailure) {
			warnedFailure = true;
			LOGGER.info("离屏头像{}，退化为刷怪蛋/色点 | {}", what, e.toString());
		}
	}
}
