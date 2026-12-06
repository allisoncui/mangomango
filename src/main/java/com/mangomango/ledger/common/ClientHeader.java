// Generated using Claude Code.

package com.mangomango.ledger.common;

/** Constants and checks for identifying the calling client program. */
public final class ClientHeader {

  /** Header every request carries to identify the calling client. */
  public static final String NAME = "X-Client-Id";

  /**
   * Longest accepted client ID. It matches the width of the {@code client_id} columns, so an
   * over-long ID is refused here rather than by the database.
   */
  public static final int MAX_LENGTH = 255;

  /**
   * Optional header naming which running instance of a client sent the request, so several copies
   * of one client program on different machines can be told apart.
   */
  public static final String INSTANCE_NAME = "X-Client-Instance";

  /** Longest accepted instance name, matching the limit on {@code projectTag}. */
  public static final int MAX_INSTANCE_LENGTH = 100;

  private ClientHeader() {}

  /**
   * Returns the client ID with surrounding whitespace removed, so {@code " demo "} and
   * {@code "demo"} are the same client.
   *
   * @throws ValidationException if the header value is null, blank, or longer than
   *     {@link #MAX_LENGTH} characters
   */
  public static String require(String clientId) {
    if (clientId == null || clientId.isBlank()) {
      throw new ValidationException(NAME + " header must not be blank");
    }
    String trimmed = clientId.trim();
    if (trimmed.length() > MAX_LENGTH) {
      throw new ValidationException(
          NAME + " header must be at most " + MAX_LENGTH + " characters");
    }
    return trimmed;
  }

  /**
   * Returns the trimmed instance name, or null when the header is absent or blank. The header is
   * optional: a client that does not report an instance still has its usage recorded, just without
   * instance attribution.
   *
   * @throws ValidationException if the trimmed value is longer than {@link #MAX_INSTANCE_LENGTH}
   */
  public static String optionalInstance(String clientInstance) {
    if (clientInstance == null || clientInstance.isBlank()) {
      return null;
    }
    String trimmed = clientInstance.trim();
    if (trimmed.length() > MAX_INSTANCE_LENGTH) {
      throw new ValidationException(
          INSTANCE_NAME + " header must be at most " + MAX_INSTANCE_LENGTH + " characters");
    }
    return trimmed;
  }
}
