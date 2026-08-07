package com.pvo.client.capture;

/**
 * Decides whether a captured snapshot of a container is trustworthy enough to write over a
 * vault's stored contents.
 *
 * <p>The question is not obvious, because an all-empty snapshot is ambiguous: it is either a
 * vault the player emptied or a screen that closed before its contents arrived. Getting it wrong
 * in the second direction destroys a real capture, so the rule lives here on its own, free of
 * Minecraft types, and is unit tested on a bare JVM.
 */
public final class CommitPolicy {
	/**
	 * How many ticks a container must have been observed before an all-empty snapshot of it is
	 * believed -- one second at the normal 20 ticks per second.
	 *
	 * <p>The server sends a container's contents in a packet of its own, which lands a tick or
	 * more after the one that opened the screen, so the earliest snapshots are all-empty
	 * regardless of what the container really holds. This is a deliberately generous margin over
	 * the round trip rather than a measured figure.
	 */
	public static final int EMPTY_CAPTURE_MIN_TICKS = 20;

	private CommitPolicy() {
	}

	/**
	 * Whether a snapshot should be written to the profile.
	 *
	 * <p>A snapshot holding any item is always believed: contents that arrived cannot be
	 * mistaken for contents that did not. An all-empty snapshot is believed only once the
	 * container has been observed long enough that its contents must have arrived. The
	 * asymmetry is the point -- rejecting wrongly leaves a just-emptied vault reading stale
	 * until it is opened again, while accepting wrongly erases a real capture.
	 *
	 * @param slotCount      container slots in the snapshot, excluding the player's own inventory
	 * @param sawItems       whether any slot has held an item at any point while observing
	 * @param ticksObserved  ticks on which the container's slots were read
	 */
	public static boolean shouldCommit(int slotCount, boolean sawItems, int ticksObserved) {
		if (slotCount <= 0) {
			// Nothing was ever captured: either the contents never arrived, or the menu has no
			// container behind it at all. Either way there is nothing to write.
			return false;
		}

		return sawItems || ticksObserved >= EMPTY_CAPTURE_MIN_TICKS;
	}
}
