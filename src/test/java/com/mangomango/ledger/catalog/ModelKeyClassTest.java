// Generated using Claude Code.

package com.mangomango.ledger.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Locale;
import org.junit.jupiter.api.Test;

/**
 * Class test for {@link ModelKey}: {@code of}, {@code normalize}, {@code equals} and
 * {@code toString} are used together the way the catalog and usage code use them, to look up
 * the same model however a client spells it.
 */
class ModelKeyClassTest {

  @Test
  void differentlySpelledNamesProduceEqualKeys() {
    ModelKey spelledByClient = ModelKey.of("  OpenAI ", "GPT-4o ");
    ModelKey stored = new ModelKey("openai", "gpt-4o");

    assertThat(spelledByClient).isEqualTo(stored).hasSameHashCodeAs(stored);
    assertThat(spelledByClient.toString()).isEqualTo("openai/gpt-4o");
  }

  @Test
  void normalizeMatchesWhatOfStores() {
    ModelKey key = ModelKey.of(" Google ", " Gemini-2.0-Flash");

    assertThat(key.provider()).isEqualTo(ModelKey.normalize(" Google "));
    assertThat(key.modelId()).isEqualTo(ModelKey.normalize(" Gemini-2.0-Flash"));
  }

  @Test
  void nullStaysNullSoOptionalFiltersStayUnset() {
    assertThat(ModelKey.normalize(null)).isNull();
  }

  @Test
  void lowerCasingDoesNotDependOnTheServerLocale() {
    Locale original = Locale.getDefault();
    try {
      // In Turkish, "I".toLowerCase() is a dotless "ı", which would split one model in two.
      Locale.setDefault(Locale.forLanguageTag("tr-TR"));

      assertThat(ModelKey.of("OPENAI", "GPT-4O-MINI").toString())
          .isEqualTo("openai/gpt-4o-mini");
    } finally {
      Locale.setDefault(original);
    }
  }
}
