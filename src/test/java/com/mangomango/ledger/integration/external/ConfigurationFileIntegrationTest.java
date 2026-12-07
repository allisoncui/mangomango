// Generated using Claude Code.

package com.mangomango.ledger.integration.external;

import static org.assertj.core.api.Assertions.assertThat;

import com.mangomango.ledger.common.LedgerProperties;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;
import org.yaml.snakeyaml.Yaml;

/**
 * External integration with configuration files: reads the real {@code application.yml} the way
 * Spring Boot does and binds it to the service's configuration classes, and checks it agrees with
 * {@code docker-compose.yml}. Catches renamed keys, wrong types and defaults that no longer match
 * the local database before the service fails to start.
 */
class ConfigurationFileIntegrationTest {

  private List<PropertySource<?>> documents;

  @BeforeEach
  void loadApplicationYaml() throws IOException {
    documents = new YamlPropertySourceLoader()
        .load("application.yml", new ClassPathResource("application.yml"));
  }

  private PropertySource<?> defaultDocument() {
    return documents.get(0);
  }

  private PropertySource<?> postgresDocument() {
    return documents.stream()
        .filter(d -> "postgres".equals(d.getProperty("spring.config.activate.on-profile")))
        .findFirst().orElseThrow();
  }

  /** Resolves the postgres profile's settings as if only {@code environment} were set. */
  private StandardEnvironment postgresEnvironment(Map<String, Object> environment) {
    StandardEnvironment env = new StandardEnvironment();
    env.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
    env.getPropertySources().remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
    env.getPropertySources().addFirst(postgresDocument());
    env.getPropertySources().addLast(new MapPropertySource("environment", environment));
    return env;
  }

  @Test
  void ledgerSettingsBindToLedgerProperties() {
    LedgerProperties properties = new Binder(ConfigurationPropertySources.from(defaultDocument()))
        .bind("ledger", LedgerProperties.class).get();

    assertThat(properties.adminClients()).containsExactly("admin");
    assertThat(properties.seedCatalog()).isTrue();
    assertThat(properties.recommendationLookbackDays()).isEqualTo(30);
  }

  @Test
  void defaultProfileUsesInMemoryH2AndTheJsonAndJpaSettingsTheApiDependsOn() {
    PropertySource<?> defaults = defaultDocument();

    assertThat((String) defaults.getProperty("spring.datasource.url")).startsWith("jdbc:h2:mem:");
    assertThat(defaults.getProperty("spring.jackson.serialization.write-dates-as-timestamps"))
        .isEqualTo(false);
    assertThat(defaults.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("update");
    assertThat(defaults.getProperty("spring.jpa.open-in-view")).isEqualTo(false);
  }

  @Test
  void postgresProfileTakesItsConnectionFromEnvironmentVariables() {
    StandardEnvironment env = postgresEnvironment(Map.of(
        "DB_URL", "jdbc:postgresql://db.internal:5432/prod",
        "DB_USER", "svc",
        "DB_PASSWORD", "secret"));

    assertThat(env.getProperty("spring.datasource.url"))
        .isEqualTo("jdbc:postgresql://db.internal:5432/prod");
    assertThat(env.getProperty("spring.datasource.username")).isEqualTo("svc");
    assertThat(env.getProperty("spring.datasource.password")).isEqualTo("secret");
  }

  @Test
  @SuppressWarnings("unchecked")
  void postgresProfileDefaultsMatchTheDatabaseDockerComposeStarts() throws IOException {
    StandardEnvironment env = postgresEnvironment(Map.of());
    Map<String, Object> compose;
    try (Reader reader = Files.newBufferedReader(Path.of("docker-compose.yml"))) {
      compose = new Yaml().load(reader);
    }
    Map<String, Object> postgres =
        (Map<String, Object>) ((Map<String, Object>) compose.get("services")).get("postgres");
    Map<String, Object> variables = (Map<String, Object>) postgres.get("environment");

    assertThat(env.getProperty("spring.datasource.url")).isEqualTo(
        "jdbc:postgresql://localhost:5432/" + variables.get("POSTGRES_DB"));
    assertThat(env.getProperty("spring.datasource.username"))
        .isEqualTo(variables.get("POSTGRES_USER"));
    assertThat(env.getProperty("spring.datasource.password"))
        .isEqualTo(variables.get("POSTGRES_PASSWORD"));
    assertThat((List<String>) postgres.get("ports")).contains("5432:5432");
  }
}
