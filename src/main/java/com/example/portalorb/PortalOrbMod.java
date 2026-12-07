package com.example.portalorb;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;

public class PortalOrbMod implements ModInitializer {
	public static final String MOD_ID = "portalorb";

	@Override
	public void onInitialize() {
		ModItems.init();
		ServerTickEvents.END_SERVER_TICK.register(PortalManager::tick);
		ServerLifecycleEvents.SERVER_STOPPING.register(server -> PortalManager.clear());
	}
}
