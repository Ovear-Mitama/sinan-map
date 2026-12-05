package sinanmap.client.map.render;

import net.minecraft.resources.Identifier;

public record TileVariants(SmoothedDynamicTexture day, Identifier dayId,
		SmoothedDynamicTexture night, Identifier nightId,
		ResampledTexture daySharp, Identifier daySharpId,
		ResampledTexture nightSharp, Identifier nightSharpId) {

	void releaseGpu() {
		day.releaseGpu();
		night.releaseGpu();
	}

	void reacquireGpu() {
		day.reacquireGpu();
		night.reacquireGpu();
	}

	void close() {
		day.close();
		night.close();
		daySharp.close();
		nightSharp.close();
	}
}
