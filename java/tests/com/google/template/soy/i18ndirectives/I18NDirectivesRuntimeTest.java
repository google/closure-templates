/*
 * Copyright 2026 Google Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.google.template.soy.i18ndirectives;

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;

import com.google.template.soy.data.restricted.FloatData;
import com.google.template.soy.data.restricted.IntegerData;
import com.google.template.soy.data.restricted.StringData;
import com.ibm.icu.text.CompactDecimalFormat;
import com.ibm.icu.text.CompactDecimalFormat.CompactStyle;
import com.ibm.icu.text.NumberFormat;
import com.ibm.icu.util.ULocale;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.junit.runners.JUnit4;

/** Unit tests for {@link I18NDirectivesRuntime}. */
@RunWith(JUnit4.class)
public final class I18NDirectivesRuntimeTest {

  private static String uncachedFormat(
      ULocale uLocale,
      double number,
      String formatType,
      String numbersKeyword,
      Integer minFractionDigits,
      Integer maxFractionDigits) {
    if (numbersKeyword != null && !numbersKeyword.equals("native")) {
      uLocale = uLocale.setKeywordValue("numbers", numbersKeyword);
    }
    NumberFormat nf =
        switch (formatType) {
          case "decimal" -> NumberFormat.getInstance(uLocale);
          case "percent" -> NumberFormat.getPercentInstance(uLocale);
          case "currency" -> NumberFormat.getCurrencyInstance(uLocale);
          case "scientific" -> NumberFormat.getScientificInstance(uLocale);
          case "compact_short" -> CompactDecimalFormat.getInstance(uLocale, CompactStyle.SHORT);
          case "compact_long" -> CompactDecimalFormat.getInstance(uLocale, CompactStyle.LONG);
          default -> throw new IllegalArgumentException(formatType);
        };
    if (minFractionDigits != null || maxFractionDigits != null) {
      if (maxFractionDigits == null) {
        maxFractionDigits = minFractionDigits;
      }
      if (minFractionDigits != null) {
        nf.setMinimumFractionDigits(minFractionDigits);
      }
      nf.setMaximumFractionDigits(maxFractionDigits);
    } else if (nf instanceof CompactDecimalFormat compactFormat) {
      compactFormat.setMaximumSignificantDigits(3);
    }
    if (number == -0.0) {
      number = 0.0;
    }
    return nf.format(number);
  }

  @Test
  public void formatNum_allFormatTypesAndRepeatedCacheHitsMatchUncached() {
    String[] formatTypes = {
      "decimal", "percent", "currency", "scientific", "compact_short", "compact_long"
    };
    ULocale[] locales = {
      ULocale.US,
      ULocale.UK,
      ULocale.GERMAN,
      ULocale.SIMPLIFIED_CHINESE,
      I18nUtils.parseULocale("ar-EG"),
      I18nUtils.parseULocale("fa"),
      I18nUtils.parseULocale("pt_BR"),
    };
    double[] values = {-0.0, 0.0, 0.455, 12345.6789, 10432100.0, -9876.5};
    String[] keywords = {null, "native", "latn", "local"};

    for (int pass = 0; pass < 5; pass++) {
      for (ULocale locale : locales) {
        for (String formatType : formatTypes) {
          for (String keyword : keywords) {
            for (double v : values) {
              String expected = uncachedFormat(locale, v, formatType, keyword, null, null);
              String actual =
                  I18NDirectivesRuntime.format(v, formatType, keyword, null, null, locale);
              assertThat(actual).isEqualTo(expected);
            }
          }
        }
      }
    }
  }

  @Test
  public void formatNum_fractionDigitCombinationsAndEvictionBeyondCapacity() {
    // Exercise > 64 distinct keys on one thread to verify LRU eviction and exact parity.
    for (int i = 0; i < 100; i++) {
      int min = i % 10;
      int max = min + (i / 10);
      double val = 123.456789;
      String expected = uncachedFormat(ULocale.US, val, "decimal", null, min, max);
      assertThat(
              I18NDirectivesRuntime.format(
                  val, "decimal", null, (double) min, (double) max, ULocale.US))
          .isEqualTo(expected);
      // Also test minFractionDigits-only normalization (max == null -> max = min).
      String expectedSingle = uncachedFormat(ULocale.US, val, "decimal", "native", min, null);
      assertThat(
              I18NDirectivesRuntime.formatNum(
                  FloatData.forValue(val),
                  "decimal",
                  "native",
                  IntegerData.forValue(min),
                  null,
                  ULocale.US))
          .isEqualTo(expectedSingle);
    }
    // Re-query an evicted early key to confirm clean recomputation.
    assertThat(I18NDirectivesRuntime.format(123.456789, "decimal", null, 0.0, 0.0, ULocale.US))
        .isEqualTo(uncachedFormat(ULocale.US, 123.456789, "decimal", null, 0, 0));
  }

  @Test
  public void formatNum_edgeInputsAndExceptionsAreNotCached() {
    assertThat(I18NDirectivesRuntime.formatNum(null, "decimal", null, null, null, ULocale.US))
        .isEmpty();
    assertThat(
            I18NDirectivesRuntime.formatNum(
                StringData.forValue("abc"), "decimal", null, null, null, ULocale.US))
        .isEqualTo("NaN");
    assertThat(
            I18NDirectivesRuntime.formatNum(
                FloatData.forValue(-0.0), "decimal", null, null, null, ULocale.US))
        .isEqualTo("0");
    assertThat(I18NDirectivesRuntime.format(Double.NaN, ULocale.US))
        .isEqualTo(uncachedFormat(ULocale.US, Double.NaN, "decimal", null, null, null));
    assertThat(I18NDirectivesRuntime.format(Double.POSITIVE_INFINITY, ULocale.US))
        .isEqualTo(
            uncachedFormat(ULocale.US, Double.POSITIVE_INFINITY, "decimal", null, null, null));
    // Negative, inverted (min > max), and max-only fraction digits match ICU behavior.
    assertThat(I18NDirectivesRuntime.format(12.345, "decimal", null, null, 2.0, ULocale.US))
        .isEqualTo(uncachedFormat(ULocale.US, 12.345, "decimal", null, null, 2));
    assertThat(I18NDirectivesRuntime.format(12.345, "decimal", null, -1.0, 2.0, ULocale.US))
        .isEqualTo(uncachedFormat(ULocale.US, 12.345, "decimal", null, -1, 2));
    assertThat(I18NDirectivesRuntime.format(12.345, "decimal", null, 4.0, 2.0, ULocale.US))
        .isEqualTo(uncachedFormat(ULocale.US, 12.345, "decimal", null, 4, 2));

    // CompactDecimalFormat both with and without fraction digits.
    for (String style : new String[] {"compact_short", "compact_long"}) {
      for (int pass = 0; pass < 4; pass++) {
        assertThat(I18NDirectivesRuntime.format(12345.6, style, null, null, null, ULocale.US))
            .isEqualTo(uncachedFormat(ULocale.US, 12345.6, style, null, null, null));
        assertThat(I18NDirectivesRuntime.format(12345.6, style, null, 2.0, 2.0, ULocale.US))
            .isEqualTo(uncachedFormat(ULocale.US, 12345.6, style, null, 2, 2));
        assertThat(I18NDirectivesRuntime.format(12345.6, style, null, null, 1.0, ULocale.US))
            .isEqualTo(uncachedFormat(ULocale.US, 12345.6, style, null, null, 1));
      }
    }

    // Algorithmic numbering systems (RuleBasedNumberFormat) match uncached across repeated calls.
    for (String algKeyword : new String[] {"roman", "hebr"}) {
      for (int pass = 0; pass < 4; pass++) {
        for (double v : new double[] {1, 42, 2026}) {
          assertThat(I18NDirectivesRuntime.format(v, "decimal", algKeyword, null, null, ULocale.US))
              .isEqualTo(uncachedFormat(ULocale.US, v, "decimal", algKeyword, null, null));
        }
      }
    }

    for (int i = 0; i < 3; i++) {
      assertThrows(
          IllegalArgumentException.class,
          () -> I18NDirectivesRuntime.format(1, "invalid_type", ULocale.US));
      assertThrows(
          NullPointerException.class, () -> I18NDirectivesRuntime.format(1, null, ULocale.US));
      assertThrows(
          NullPointerException.class,
          () -> I18NDirectivesRuntime.format(1, "decimal", "latn", null, null, null));
    }
  }

  @Test
  public void formatNum_concurrentThreadsProduceExactResults() throws Exception {
    int threads = 8;
    ExecutorService executor = Executors.newFixedThreadPool(threads);
    CountDownLatch start = new CountDownLatch(1);
    String[] types = {
      "decimal", "percent", "currency", "scientific", "compact_short", "compact_long"
    };
    ULocale[] locales = {ULocale.US, ULocale.GERMAN, ULocale.UK, I18nUtils.parseULocale("ar-EG")};
    try {
      List<Future<Void>> futures = new ArrayList<>();
      for (int t = 0; t < threads; t++) {
        int tid = t;
        futures.add(
            executor.submit(() -> {
              start.await();
              for (int i = 0; i < 200; i++) {
                ULocale loc = locales[(tid + i) % locales.length];
                String type = types[(tid + i) % types.length];
                double val = (i + 1) * 1234.56;
                String expected = uncachedFormat(loc, val, type, null, null, null);
                String actual = I18NDirectivesRuntime.format(val, type, loc);
                assertThat(actual).isEqualTo(expected);
              }
              return null;
            }));
      }
      start.countDown();
      for (Future<Void> f : futures) {
        f.get();
      }
    } finally {
      executor.shutdownNow();
    }
  }
}
