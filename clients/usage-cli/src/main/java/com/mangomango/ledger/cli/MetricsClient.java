// Generated using Claude Code.

package com.mangomango.ledger.cli;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

/**
 * Reads usage metrics, budget rules and a savings analysis from the ledger service. It never
 * changes anything on the service: the savings analysis is a POST only because it takes a
 * request body.
 */
public class MetricsClient {

  /** Path of the service's usage-metrics operation. */
  public static final String PATH = "/api/v1/usage/metrics";

  /** Path of the service's budget-rules operation. */
  public static final String BUDGETS_PATH = "/api/v1/budgets";

  /** Path of the service's savings-analysis operation. */
  public static final String SAVINGS_PATH = "/api/v1/savings/analysis";

  private static final Duration TIMEOUT = Duration.ofSeconds(20);

  // HTTP/1.1: over plain http the default HTTP/2 client sends an h2c Upgrade header, which the
  // Cloud Run proxy (gcloud run services proxy) rejects with HTTP 500.
  private final HttpClient http =
      HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
  private final ObjectMapper mapper =
      new ObjectMapper().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

  /**
   * Fetches the metrics described by {@code options}.
   *
   * @param options parsed command line
   * @return the service's response
   * @throws CliException when the service cannot be reached, refuses the request, or returns a
   *     body this client cannot read
   */
  public UsageSummaryDto fetch(CliOptions options) {
    URI uri = uri(options, PATH + metricsQuery(options));
    return read(send(options, request(options, uri).GET()), uri, UsageSummaryDto.class);
  }

  /**
   * Fetches every budget rule of the client, each with its spending in the current period.
   *
   * @param options parsed command line; only the base URL and client ID are used
   * @return the rules, in the order the service lists them
   * @throws CliException as {@link #fetch(CliOptions)} does
   */
  public List<BudgetDto> fetchBudgets(CliOptions options) {
    URI uri = uri(options, BUDGETS_PATH);
    BudgetDto[] rules = read(send(options, request(options, uri).GET()), uri, BudgetDto[].class);
    return rules == null ? List.of() : List.of(rules);
  }

  /**
   * Asks the service what the month's calls would have cost under other catalog models.
   *
   * @param options parsed command line; the month and project filter are sent, the instance
   *     filter is not, because the analysis does not support it
   * @return the service's analysis
   * @throws CliException as {@link #fetch(CliOptions)} does
   */
  public SavingsDto fetchSavings(CliOptions options) {
    ObjectNode body =
        mapper
            .createObjectNode()
            .put("start", options.range().start().toString())
            .put("end", options.range().end().toString());
    if (options.project() != null) {
      body.put("projectTag", options.project());
    }
    URI uri = uri(options, SAVINGS_PATH);
    HttpRequest.Builder post =
        request(options, uri)
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body.toString()));
    return read(send(options, post), uri, SavingsDto.class);
  }

  private static HttpRequest.Builder request(CliOptions options, URI uri) {
    return HttpRequest.newBuilder(uri).header("X-Client-Id", options.clientId()).timeout(TIMEOUT);
  }

  /** Sends the request and returns the body of a 2xx response. */
  private String send(CliOptions options, HttpRequest.Builder request) {
    HttpResponse<String> response;
    try {
      response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    } catch (IOException | InterruptedException e) {
      throw new CliException(
          "Could not reach the ledger service at " + options.baseUrl() + ": " + e.getMessage());
    }

    if (response.statusCode() / 100 != 2) {
      throw new CliException(
          "The ledger service returned HTTP "
              + response.statusCode()
              + ": "
              + errorMessage(response.body()));
    }
    return response.body();
  }

  private <T> T read(String body, URI uri, Class<T> type) {
    try {
      return mapper.readValue(body, type);
    } catch (IOException e) {
      throw new CliException("Could not read the response from " + uri + ": " + e.getMessage());
    }
  }

  private static String metricsQuery(CliOptions options) {
    StringBuilder query =
        new StringBuilder("?start=")
            .append(encode(options.range().start().toString()))
            .append("&end=")
            .append(encode(options.range().end().toString()));
    if (options.project() != null) {
      query.append("&project=").append(encode(options.project()));
    }
    if (options.instance() != null) {
      query.append("&instance=").append(encode(options.instance()));
    }
    return query.toString();
  }

  private static URI uri(CliOptions options, String pathAndQuery) {
    try {
      URI uri = new URI(options.baseUrl() + pathAndQuery);
      if (uri.getScheme() == null || uri.getHost() == null) {
        throw new CliException("--base-url must be an absolute http(s) URL: " + options.baseUrl());
      }
      return uri;
    } catch (URISyntaxException e) {
      throw new CliException("--base-url is not a valid URL: " + options.baseUrl());
    }
  }

  private static String encode(String value) {
    return URLEncoder.encode(value, StandardCharsets.UTF_8);
  }

  /** Returns the service's error message, or the raw body when it is not a JSON error. */
  private String errorMessage(String body) {
    if (body == null || body.isBlank()) {
      return "(no response body)";
    }
    try {
      JsonNode message = mapper.readTree(body).path("message");
      return message.isTextual() ? message.asText() : body.strip();
    } catch (IOException e) {
      return body.strip();
    }
  }
}
