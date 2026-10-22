package com.pvo.gametest.mixin;

import com.google.gson.JsonArray;
import com.pvo.client.data.ItemCodecs;
import com.pvo.gametest.DecodeFault;

import net.minecraft.world.item.ItemStack;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

/** Test-only: makes {@code decodeStacks} throw while {@link DecodeFault} is armed. */
@Mixin(value = ItemCodecs.class, remap = false)
public abstract class ItemCodecsDecodeFault {
	@Inject(method = "decodeStacks", at = @At("HEAD"))
	private static void pvo$fail(JsonArray arr, CallbackInfoReturnable<List<ItemStack>> cir) {
		if (DecodeFault.armed()) {
			DecodeFault.hit();
			throw new IllegalStateException("forced decode failure (gametest)");
		}
	}
}
