package dev.cosplaynames.client;

import net.minecraft.client.texture.NativeImage;

import java.io.IOException;

/** Guesses the arm model from a skin file. Only used when Mojang's metadata is unavailable. */
public final class SkinPixels {
	private SkinPixels() {
	}

	/** Slim skins leave the two rightmost columns of the wide right-arm area fully transparent. */
	public static boolean looksSlim(byte[] png) {
		try (NativeImage image = NativeImage.read(png)) {
			if (image.getWidth() != 64 || image.getHeight() != 64) {
				return false;
			}

			for (int x = 54; x < 56; x++) {
				for (int y = 20; y < 32; y++) {
					if (image.getColorArgb(x, y) >>> 24 != 0) {
						return false;
					}
				}
			}

			return true;
		} catch (IOException | RuntimeException e) {
			return false;
		}
	}
}
