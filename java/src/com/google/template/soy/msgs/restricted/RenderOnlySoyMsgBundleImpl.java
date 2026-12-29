/*
 * Copyright 2013 Google Inc.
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

package com.google.template.soy.msgs.restricted;

import static java.util.Comparator.comparingLong;

import com.google.auto.value.AutoValue;
import com.google.common.annotations.VisibleForTesting;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.Iterables;
import com.google.template.soy.internal.i18n.BidiGlobalDir;
import com.google.template.soy.msgs.GrammaticalGender;
import com.google.template.soy.msgs.SoyMsgBundle;
import com.ibm.icu.util.ULocale;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import javax.annotation.Nullable;

/**
 * Represents all renderable messages in a locale.
 *
 * <p>This saves significant memory from the normal SoyMsgBundleImpl, but doesn't store details like
 * message descriptions. This also has small runtime performance penalties, such as using binary
 * search instead of hash tables, constructing wrapper objects on the fly, and computing properties
 * of the message instead of storing them.
 */
public final class RenderOnlySoyMsgBundleImpl extends SoyMsgBundle {

  /** A minimal {@link SoyMsg} representation that is required for this implementation. */
  @AutoValue
  public abstract static class RenderOnlySoyMsg {
    public static RenderOnlySoyMsg create(long id, SoyMsgRawParts parts) {
      return new AutoValue_RenderOnlySoyMsgBundleImpl_RenderOnlySoyMsg(id, parts);
    }

    @Nullable
    public static RenderOnlySoyMsg create(SoyMsg msg) {
      if (isValidMsgPartsForSoyRendering(msg.getParts())) {
        return new AutoValue_RenderOnlySoyMsgBundleImpl_RenderOnlySoyMsg(
            msg.getId(), SoyMsgRawParts.fromMsgParts(msg.getParts()));
      }

      return null;
    }

    abstract long id();

    abstract SoyMsgRawParts parts();

    RenderOnlySoyMsg() {}
  }

  /** The language/locale string of this bundle's messages. */
  private final String localeString;

  private final ULocale locale;
  private final boolean isRtl;

  private final RenderOnlyMsgIndex.Accessor accessor;
  private final int size;

  /**
   * Constructs a map of render-only soy messages. This implementation saves memory but doesn't
   * store all fields necessary during extraction.
   *
   * @param localeString The language/locale string of this bundle of messages, or null if unknown.
   *     Should only be null for bundles newly extracted from source files. Should always be set for
   *     bundles parsed from message files/resources.
   * @param bundle The list of messages. List order will become the iteration order. Duplicate
   *     message ID's are not permitted.
   */
  @VisibleForTesting
  RenderOnlySoyMsgBundleImpl(
      RenderOnlyMsgIndex messageIndex, @Nullable String localeString, SoyMsgBundle bundle) {
    this(
        messageIndex,
        localeString,
        Iterables.filter(Iterables.transform(bundle, RenderOnlySoyMsg::create), m -> m != null));
  }

  /**
   * Constructs a map of render-only soy messages. This implementation saves memory but doesn't
   * store all fields necessary during extraction.
   *
   * @param localeString The language/locale string of this bundle of messages, or null if unknown.
   *     Should only be null for bundles newly extracted from source files. Should always be set for
   *     bundles parsed from message files/resources.
   * @param msgs The list of messages. List order will become the iteration order. Duplicate message
   *     ID's are not permitted.
   */
  public RenderOnlySoyMsgBundleImpl(
      RenderOnlyMsgIndex messageIndex,
      @Nullable String localeString,
      Iterable<RenderOnlySoyMsg> msgs) {

    this.localeString = localeString;
    this.locale = localeString == null ? null : new ULocale(localeString);
    this.isRtl = BidiGlobalDir.forStaticLocale(localeString) == BidiGlobalDir.RTL;

    var copy = ImmutableList.copyOf(msgs);
    this.accessor = messageIndex.buildAccessor(copy);
    this.size = copy.size();
  }

  /** Copies a RenderOnlySoyMsgBundleImpl, replacing only the localeString. */
  public RenderOnlySoyMsgBundleImpl(
      @Nullable String localeString, RenderOnlySoyMsgBundleImpl exemplar) {

    this.localeString = localeString;
    this.locale = localeString == null ? null : new ULocale(localeString);
    this.isRtl = BidiGlobalDir.forStaticLocale(localeString) == BidiGlobalDir.RTL;
    this.accessor = exemplar.accessor;
    this.size = exemplar.size;
  }

  /** Brings a message back to life from only its ID and parts. */
  // The constructor guarantees the type of ImmutableList.
  private SoyMsg resurrectMsg(long id, SoyMsgRawParts rawParts) {
    return SoyMsg.builder()
        .setId(id)
        .setLocaleString(localeString)
        .setIsPlrselMsg(rawParts.isPlrselMsg())
        .setParts(rawParts.toSoyMsgParts())
        .build();
  }

  @Override
  public String getLocaleString() {
    return localeString;
  }

  @Override
  @Nullable
  public ULocale getLocale() {
    return locale;
  }

  @Override
  public boolean isRtl() {
    return isRtl;
  }


  @Nullable
  @Override
  public SoyMsg getMsg(long msgId) {
    var value = this.accessor.getParts(msgId);
    return value != null ? resurrectMsg(msgId, value) : null;
  }

  @Override
  public boolean hasMsg(long msgId) {
    return this.accessor.has(msgId);
  }

  @Nullable
  @Override
  public SoyMsgRawParts getMsgPartsForRendering(
      long msgId, GrammaticalGender viewerGrammaticalGender) {
    SoyMsgRawParts parts = this.accessor.getParts(msgId);
    if (parts instanceof SoyMsgViewerGrammaticalGenderPartForRendering) {
      return ((SoyMsgViewerGrammaticalGenderPartForRendering) parts)
          .getSoyMsgRawPartsForGender(viewerGrammaticalGender);
    }
    return parts;
  }

  @Override
  @Nullable
  public String getBasicTranslation(long msgId, GrammaticalGender viewerGrammaticalGender) {
    return this.accessor.getBasicTranslation(msgId, viewerGrammaticalGender);
  }

  @Override
  public int getNumMsgs() {
    return size;
  }

  @Override
  public Iterator<SoyMsg> iterator() {
    // This is lame, but we are supposed to be sorted, so just copy and sort all the messages.
    // We could do something more efficient, but this is not a hot path. In fact this method is
    // never called in production.
    List<SoyMsg> msgs = new ArrayList<>(size);
    accessor.forEach((id, parts) -> msgs.add(resurrectMsg(id, parts)));
    Collections.sort(msgs, comparingLong(SoyMsg::getId));
    return msgs.iterator();
  }

  /**
   * Not every message that we might parse out of an XTB is valid for soy renderings. Notably we
   * require non-empty messages, allow at most a single top level viewer grammatical gender clause
   * (with non-empty cases, non-null gender specs, and non-empty non-gender case parts), and allow
   * at most a single plural or select clause per level; our memory optimization relies on this.
   *
   * <p>Such messages are allowed by the spec but are not used by soy so we can safely ignore them.
   */
  static boolean isValidMsgPartsForSoyRendering(ImmutableList<SoyMsgPart> parts) {
    if (parts.isEmpty()) {
      return false;
    }
    if (parts.size() == 1 && parts.get(0) instanceof SoyMsgViewerGrammaticalGenderPart genderPart) {
      if (genderPart.getCases().isEmpty()) {
        return false;
      }
      for (var casePart : genderPart.getCases()) {
        if (casePart.spec() == null
            || casePart.parts().isEmpty()
            || !isValidMsgPartsWithoutGender(casePart.parts())) {
          return false;
        }
      }
      return true;
    }
    return isValidMsgPartsWithoutGender(parts);
  }

  private static boolean isValidMsgPartsWithoutGender(ImmutableList<SoyMsgPart> parts) {
    int numPlrSel = 0;
    for (SoyMsgPart part : parts) {
      if (part instanceof SoyMsgViewerGrammaticalGenderPart) {
        return false;
      }
      if (part instanceof SoyMsgPluralPart || part instanceof SoyMsgSelectPart) {
        numPlrSel++;
      }
    }
    if (numPlrSel == 0) {
      return true;
    }
    if (numPlrSel > 1 || parts.size() != 1) {
      // if there is a plr/sel part, it should be the only part.
      return false;
    }
    if (parts.get(0) instanceof SoyMsgPluralPart pluralPart) {
      return areValidCasesWithoutGender(pluralPart.getCases());
    }
    if (parts.get(0) instanceof SoyMsgSelectPart selectPart) {
      return areValidCasesWithoutGender(selectPart.getCases());
    }
    return true;
  }

  private static boolean areValidCasesWithoutGender(List<? extends SoyMsgPart.Case<?>> cases) {
    for (var casePart : cases) {
      if (!isValidMsgPartsWithoutGender(casePart.parts())) {
        return false;
      }
    }
    return true;
  }
}
