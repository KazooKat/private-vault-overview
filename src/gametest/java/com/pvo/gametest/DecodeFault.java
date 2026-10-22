package com.pvo.gametest;

/**
 * Switch for {@code ItemCodecsDecodeFault}: while armed, every {@code ItemCodecs.decodeStacks}
 * call throws, and each one is counted. No stored data found so far makes the real decoder throw
 * (a slot it cannot read becomes an "Unknown item" barrier), so this is how the test reaches the
 * gallery's handling of a failed decode. Used on the client thread only.
 */
public final class DecodeFault {
	private static boolean armed;
	private static int calls;

	private DecodeFault() {
	}

	public static void arm() {
		armed = true;
		calls = 0;
	}

	public static void disarm() {
		armed = false;
	}

	public static boolean armed() {
		return armed;
	}

	/** Called by the mixin for each decode attempt while armed. */
	public static void hit() {
		calls++;
	}

	public static int calls() {
		return calls;
	}
}
