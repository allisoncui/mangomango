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
}
