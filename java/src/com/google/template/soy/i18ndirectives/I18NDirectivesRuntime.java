/*
 * Copyright 2017 Google Inc.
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

import static java.util.Comparator.comparing;

import com.google.common.collect.ImmutableList;
import com.google.template.soy.data.RecordProperty;
import com.google.template.soy.data.SoyRecord;
import com.google.template.soy.data.SoyValue;
import com.google.template.soy.data.SoyValueProvider;
import com.google.template.soy.data.restricted.NumberData;
import com.ibm.icu.text.Collator;
import com.ibm.icu.text.CompactDecimalFormat;
import com.ibm.icu.text.CompactDecimalFormat.CompactStyle;
import com.ibm.icu.text.NumberFormat;
import com.ibm.icu.text.RuleBasedCollator;
import com.ibm.icu.util.ULocale;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/** Java implementations of the i18n directives. */
public final class I18NDirectivesRuntime {
  // Creating an ICU NumberFormat is far more expensive than using one, so each thread keeps its
  // most recently used formats. NumberFormat is not thread-safe, hence one cache per thread.
  private static final int MAX_FORMAT_CACHE_SIZE = 64;
  private static final ThreadLocal<Map<NumberFormatKey, NumberFormat>> NUMBER_FORMAT_CACHE =
      ThreadLocal.withInitial(() ->
          new LinkedHashMap<>(16, 0.75f, /* accessOrder= */ true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<NumberFormatKey, NumberFormat> eldest) {
              return size() > MAX_FORMAT_CACHE_SIZE;
            }
          });

  // Components may be null. Not annotated @Nullable: AppReduce rejects declaration annotations on
  // record components.
  private record NumberFormatKey(
      ULocale uLocale,
      String formatType,
      String numbersKeyword,
      Integer minFractionDigits,
      Integer maxFractionDigits) {}

  private I18NDirectivesRuntime() {}

  @Nonnull
  public static String formatNum(
      @Nullable SoyValue number,
      String formatType,
      @Nullable String numbersKeyword,
      @Nullable NumberData minFractionDigits,
      @Nullable NumberData maxFractionDigits,
      ULocale uLocale) {
    if (number == null) {
      return "";
    } else if (number instanceof NumberData) {
      return formatInternal(
          uLocale,
          ((NumberData) number).floatValue(),
          formatType,
          numbersKeyword,
          minFractionDigits != null ? (int) minFractionDigits.floatValue() : null,
          maxFractionDigits != null ? (int) maxFractionDigits.floatValue() : null);
    } else {
      return "NaN";
    }
  }

  @Nonnull
  public static String format(Object number, ULocale uLocale) {
    return format(number, "decimal", null, null, null, uLocale);
  }

  @Nonnull
  public static String format(Object number, String formatType, ULocale uLocale) {
    return format(number, formatType, null, null, null, uLocale);
  }

  @Nonnull
  public static String format(
      Object number, String formatType, String numbersKeyword, ULocale uLocale) {
    return format(number, formatType, numbersKeyword, null, null, uLocale);
  }

  @Nonnull
  public static String format(
      Object number,
      String formatType,
      String numbersKeyword,
      Double minFractionDigits,
      ULocale uLocale) {
    return format(number, formatType, numbersKeyword, minFractionDigits, null, uLocale);
  }

  @Nonnull
  public static String format(
      Object number,
      String formatType,
      @Nullable String numbersKeyword,
      Double minFractionDigits,
      Double maxFractionDigits,
      ULocale uLocale) {
    if (number == null) {
      return "";
    }
    if (number instanceof Number) {
      Double val;
      if (number instanceof Double) {
        val = (Double) number;
      } else if (number instanceof Long) {
        val = ((Long) number).doubleValue();
      } else if (number instanceof Integer) {
        val = ((Integer) number).doubleValue();
      } else {
        val = Double.parseDouble(number.toString());
      }
      return formatInternal(
          uLocale,
          val,
          formatType,
          numbersKeyword,
          minFractionDigits == null ? null : minFractionDigits.intValue(),
          maxFractionDigits == null ? null : maxFractionDigits.intValue());
    }
    return "NaN";
  }

  /**
   * Formats a number using ICU4J. Note: If min or max fraction digits is null, the param will be
   * ignored.
   */
  private static String formatInternal(
      ULocale uLocale,
      double number,
      String formatType,
      @Nullable String numbersKeyword,
      @Nullable Integer minFractionDigits,
      @Nullable Integer maxFractionDigits) {
    Map<NumberFormatKey, NumberFormat> cache = NUMBER_FORMAT_CACHE.get();
    NumberFormatKey key =
        new NumberFormatKey(
            uLocale, formatType, numbersKeyword, minFractionDigits, maxFractionDigits);
    NumberFormat numberFormat = uLocale != null ? cache.get(key) : null;
    if (numberFormat == null) {
      // Specifically ignore the "native" anti-pattern keyword to use the locale's
      // default numbering system, while allowing explicit keywords (e.g. "latn")
      // to pass through to ICU.
      // TODO(b/553007603): Improve handling of "native" in ICU number formatting.
      if (numbersKeyword != null && !numbersKeyword.equals("native")) {
        uLocale = uLocale.setKeywordValue("numbers", numbersKeyword);
      }
      switch (formatType) {
        case "decimal":
          numberFormat = NumberFormat.getInstance(uLocale);
          break;
        case "percent":
          numberFormat = NumberFormat.getPercentInstance(uLocale);
          break;
        case "currency":
          numberFormat = NumberFormat.getCurrencyInstance(uLocale);
          break;
        case "scientific":
          numberFormat = NumberFormat.getScientificInstance(uLocale);
          break;
        case "compact_short":
          numberFormat = CompactDecimalFormat.getInstance(uLocale, CompactStyle.SHORT);
          break;
        case "compact_long":
          numberFormat = CompactDecimalFormat.getInstance(uLocale, CompactStyle.LONG);
          break;
        default:
          throw new IllegalArgumentException(
              "First argument to formatNum must be "
                  + "constant, and one of: 'decimal', 'currency', 'percent', 'scientific', "
                  + "'compact_short', or 'compact_long'.");
      }

      if (minFractionDigits != null || maxFractionDigits != null) {
        if (maxFractionDigits == null) {
          maxFractionDigits = minFractionDigits;
        }
        if (minFractionDigits != null) {
          numberFormat.setMinimumFractionDigits(minFractionDigits);
        }
        numberFormat.setMaximumFractionDigits(maxFractionDigits);
      } else if (numberFormat instanceof CompactDecimalFormat) {
        ((CompactDecimalFormat) numberFormat).setMaximumSignificantDigits(3);
      }
      if (uLocale != null) {
        cache.put(key, numberFormat);
      }
    }

    // Negative zero is not a human-readable concept. Oddly, ICU4J does not handle this
    // automatically.
    if (number == -0.0) {
      number = 0.0;
    }
    return numberFormat.format(number);
  }

  private static final RecordProperty NUMERIC = RecordProperty.get("numeric");
  private static final RecordProperty CASE_FIRST = RecordProperty.get("caseFirst");
  private static final RecordProperty SENSITIVITY = RecordProperty.get("sensitivity");

  @Nonnull
  public static ImmutableList<SoyValueProvider> localeSort(
      List<? extends SoyValueProvider> list, @Nullable SoyRecord options, ULocale uLocale) {
    RuleBasedCollator collator = (RuleBasedCollator) Collator.getInstance(uLocale);
    if (options != null) {
      if (options.hasField(NUMERIC)) {
        collator.setNumericCollation(options.getField(NUMERIC).booleanValue());
      }
      if (options.hasField(CASE_FIRST)) {
        String caseFirst = options.getField(CASE_FIRST).stringValue();
        if (caseFirst.equals("upper")) {
          collator.setUpperCaseFirst(true);
        } else if (caseFirst.equals("lower")) {
          collator.setLowerCaseFirst(true);
        }
      }
      if (options.hasField(SENSITIVITY)) {
        String sensitivity = options.getField(SENSITIVITY).stringValue();
        switch (sensitivity) {
          case "base":
            collator.setStrength(Collator.PRIMARY);
            break;
          case "accent":
            collator.setStrength(Collator.SECONDARY);
            break;
          case "case":
            collator.setStrength(Collator.TERTIARY);
            break;
          case "variant":
            collator.setStrength(Collator.IDENTICAL);
            break;
          default:
            throw new IllegalArgumentException("Bad value for sensitivity: " + sensitivity);
        }
      } else {
        // Match Intl.Collator default sensitivity (variant).
        collator.setStrength(Collator.IDENTICAL);
      }
    }
    return ImmutableList.sortedCopyOf(
        comparing((SoyValueProvider arg) -> arg.resolve().stringValue(), collator), list);
  }
}
