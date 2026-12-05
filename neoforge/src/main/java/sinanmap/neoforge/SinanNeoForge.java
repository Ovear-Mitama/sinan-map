package sinanmap.neoforge;

import net.neoforged.fml.common.Mod;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import sinanmap.common.SinanConstants;
import sinanmap.common.SinanCore;

@Mod(SinanConstants.MOD_ID)
public final class SinanNeoForge {

	private static final Logger LOGGER = LoggerFactory.getLogger(SinanConstants.MOD_ID);

	public SinanNeoForge() {
		LOGGER.info(SinanCore.banner("NeoForge"));
	}
}
