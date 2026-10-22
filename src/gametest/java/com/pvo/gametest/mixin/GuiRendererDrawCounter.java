package com.pvo.gametest.mixin;

import com.pvo.gametest.DrawStats;

import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.state.gui.GuiRenderState;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * Test-only: records how many draw calls and how many prepared elements the GUI renderer is about
 * to submit, for {@code GalleryBenchmark}. Read at the head of {@code draw()}, after
 * {@code prepare()} has turned items and text into elements and batched everything into draws,
 * and before {@code render()} clears the list at its end.
 */
@Mixin(GuiRenderer.class)
public abstract class GuiRendererDrawCounter {
	@Shadow
	@Final
	private List<?> draws;

	@Shadow
	@Final
	private GuiRenderState renderState;

	@Inject(method = "draw", at = @At("HEAD"))
	private void pvo$count(CallbackInfo ci) {
		int[] elements = new int[1];
		renderState.forEachElement(e -> elements[0]++, GuiRenderState.TraverseRange.ALL);
		DrawStats.record(draws.size(), elements[0]);
	}
}
