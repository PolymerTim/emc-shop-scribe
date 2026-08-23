package com.github.polymertim.emcshopscribe.mod;

import com.github.polymertim.emcshopscribe.core.ServerTag;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.network.chat.Component;

/**
 * Which EMC sub-server a capture happened on (D-18, docs/specs/capture-and-export.md §5).
 *
 * <p>EMC writes it into the tab-list header — {@code Empire Minecraft » SMP5} — so the client is
 * already holding the answer and the mod only has to look. The parsing rule is
 * {@code …core.ServerTag}; the one game fact here is where that text lives, which needs the mod's
 * single access-widener line because {@code PlayerTabOverlay} keeps its header private (D-20).
 *
 * <p><b>Read at the moment it is used, never cached.</b> A shop-keeping trip crosses sub-servers
 * (D-15), and a cached tag would outlive the hop that made it wrong; the live field cannot. Absent
 * or unrecognised leaves the record's {@code server} null, which is the truth in single-player and
 * the safe answer everywhere else.
 */
public final class ServerWatcher {

	private ServerWatcher() {
	}

	/** {@return the sub-server name (e.g. {@code smp5}), or null when nothing names one} */
	public static String current(Minecraft client) {
		if (client == null || client.gui == null || client.getConnection() == null) {
			return null;
		}

		PlayerTabOverlay hud = client.gui.hud.getTabList();
		Component header = hud == null ? null : hud.header;

		return header == null ? null : ServerTag.parse(header.getString());
	}
}
