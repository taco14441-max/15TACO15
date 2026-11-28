package dev.cosplaynames.skin;

/** The backend answered, and it has no skin. */
public final class SkinNotFoundException extends RuntimeException {
	private final boolean authoritative;

	/** @param authoritative true if the account itself does not exist, so no other backend can help */
	public SkinNotFoundException(String message, boolean authoritative) {
		super(message);
		this.authoritative = authoritative;
	}

	public boolean authoritative() {
		return authoritative;
	}
}
