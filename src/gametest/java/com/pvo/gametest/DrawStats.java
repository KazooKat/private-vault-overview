package com.pvo.gametest;

/**
 * The GUI renderer's last frame, as {@code GuiRendererDrawCounter} saw it: how many draw calls it
 * issued and how many elements it meshed. Written and read on the render thread.
 */
public final class DrawStats {
	private static int lastDraws;
	private static int lastElements;

	private DrawStats() {
	}

	public static void record(int draws, int elements) {
		lastDraws = draws;
		lastElements = elements;
	}

	public static int lastDraws() {
		return lastDraws;
	}

	public static int lastElements() {
		return lastElements;
	}
}
