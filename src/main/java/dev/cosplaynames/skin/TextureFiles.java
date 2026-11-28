package dev.cosplaynames.skin;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.regex.Pattern;

/** Downloaded PNGs, stored under the SHA-1 of their contents. */
public final class TextureFiles {
	private static final byte[] PNG_MAGIC = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'};
	private static final Pattern HASH = Pattern.compile("^[0-9a-f]{40}$");

	private final Path directory;

	public TextureFiles(Path directory) {
		this.directory = directory;
	}

	/** The sizes the vanilla skin loader accepts. */
	public static boolean isSkin(byte[] png) {
		int[] size = pngSize(png);
		return size != null && size[0] == 64 && (size[1] == 64 || size[1] == 32);
	}

	/** Capes (with their elytra area) are twice as wide as they are tall. */
	public static boolean isCape(byte[] png) {
		int[] size = pngSize(png);
		return size != null && size[0] == 2 * size[1] && size[0] >= 64 && size[0] <= 1024;
	}

	/** @return width and height from the IHDR chunk, or null if this is not a PNG */
	static int[] pngSize(byte[] png) {
		if (png == null || png.length < 24 || !Arrays.equals(png, 0, 8, PNG_MAGIC, 0, 8)) {
			return null;
		}

		ByteBuffer header = ByteBuffer.wrap(png, 16, 8);
		return new int[] {header.getInt(), header.getInt()};
	}

	public Path path(String hash) {
		if (hash == null || !HASH.matcher(hash).matches()) {
			throw new IllegalArgumentException("Not a texture hash: " + hash);
		}

		return directory.resolve(hash + ".png");
	}

	public boolean exists(String hash) {
		return hash != null && HASH.matcher(hash).matches() && Files.isRegularFile(path(hash));
	}

	public String store(byte[] png) {
		try {
			String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(png));
			Path target = path(hash);

			// Rewrite if the length is off, so a truncated file repairs itself.
			if (!Files.isRegularFile(target) || Files.size(target) != png.length) {
				Files.createDirectories(directory);
				Path temp = Files.createTempFile(directory, "download", ".tmp");

				try {
					Files.write(temp, png);

					try {
						Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
					} catch (AtomicMoveNotSupportedException e) {
						Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
					}
				} finally {
					Files.deleteIfExists(temp);
				}
			}

			return hash;
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}
}
