package dev.cosplaynames;

import java.util.Optional;
import java.util.regex.Pattern;

/** Turns the flattened custom name of an item into a nickname, if it is one. */
public final class NameParser {
	private static final Pattern FORMATTING = Pattern.compile("§.?", Pattern.DOTALL);
	private static final Pattern NICKNAME = Pattern.compile("^[A-Za-z0-9_]{3,16}$");
	private static final String[] PREFIXES = {"skin:", "nick:"};

	private NameParser() {
	}

	public static Optional<String> parse(String raw) {
		if (raw == null) {
			return Optional.empty();
		}

		String name = FORMATTING.matcher(raw).replaceAll("").strip();

		for (String prefix : PREFIXES) {
			if (name.regionMatches(true, 0, prefix, 0, prefix.length())) {
				name = name.substring(prefix.length()).strip();
				break;
			}
		}

		return NICKNAME.matcher(name).matches() ? Optional.of(name) : Optional.empty();
	}
}
